#include "OverflowTracker.h"
#include "ElfIdentity.h"
#include "GrpcHooks.h"
#include "SekaiBpmHook.h"
#include "SekaiLifeHook.h"
#include "SekaiFlowHook.h"
#include "SekaiReadyHook.h"
#include "UnityLoad.h"

#include <android/log.h>
#include <atomic>
#include <cstring>
#include <dlfcn.h>
#include <elf.h>
#include <fstream>
#include <jni.h>
#include <link.h>
#include <mutex>
#include <string>
#include <string_view>
#include <utility>

namespace {
constexpr char kTag[] = "LegacyGameTools";
using legacy::InstallHook;
using legacy::RemoveHook;
using legacy::NativeApi;
using legacy::LibraryLoaded;
using legacy::buildId;
using legacy::executableRange;
using TrackerFunction = bool (*)(void *, uintptr_t);
InstallHook installHook = nullptr;
RemoveHook removeHook = nullptr;
TrackerFunction originalContains = nullptr, originalInsert = nullptr, originalErase = nullptr;
std::atomic<bool> enabled{false};
legacy::UnityLoad unityLoad;
std::mutex trackingMutex, statusMutex;
OverflowTracker overflow;
std::string status = "waiting";
JavaVM *callbackVm = nullptr;
jobject terminalCallback = nullptr;
jmethodID runCallback = nullptr;
// 登録側だけが grpcHookMutex の内側で短時間取得する。フックの登録・解除中は保持しない。
std::mutex grpcDataMutex;
std::string grpcExtraRoot;
std::string grpcCombinedRoots;
legacy::GrpcHooks grpcHooks;
std::mutex grpcHookMutex;

// 既定のルート証明書に設定済みのローカル CA だけを追加し、証明書とホスト名の検証は維持する。
void overrideGrpcRoots(const char *roots) {
  const auto original = grpcHooks.originalOverrideRoots.load();
  if (!original) return;
  if (!enabled.load() || grpcHooks.state.load() != legacy::GrpcState::Active) {
    original(roots);
    return;
  }
  std::string combined;
  {
    std::lock_guard lock(grpcDataMutex);
    combined = std::string(roots ? roots : "") + "\n" + grpcExtraRoot + "\n";
    grpcCombinedRoots = combined;
  }
  // 元の関数から再入しても、呼び出し中の文字列は書き換わらない。
  original(combined.c_str());
  __android_log_print(ANDROID_LOG_INFO, kTag, "D4U local gRPC CA added");
}

void *createGrpcCredentials(const char *roots, const char *cert, const char *key) {
  const auto original = grpcHooks.originalGrpcCreateCredentials.load();
  if (!original) return nullptr;
  if (!enabled.load() || grpcHooks.state.load() != legacy::GrpcState::Active) {
    return original(roots, cert, key);
  }
  std::string combined;
  bool hasRoots = false;
  {
    std::lock_guard lock(grpcDataMutex);
    if (roots) {
      combined = std::string(roots) + "\n" + grpcExtraRoot + "\n";
      hasRoots = true;
    } else if (!grpcCombinedRoots.empty()) {
      combined = grpcCombinedRoots;
      hasRoots = true;
    }
  }
  return original(hasRoots ? combined.c_str() : nullptr, cert, key);
}

struct Profile {
  const char *buildId;
  uintptr_t contains, insert, erase;
};
// 未改変のゲームで確認した ELF ビルド ID に限り、対応するオフセットを使う。
// 別のエンジン版への流用やゲーム本体の同梱は行わない。
constexpr Profile kProfiles[] = {
    {"a2b17a2b7ba7fb959c18b4e2b3c193c0eb89568e", 0xc177b8, 0xc17884, 0xc17ac4},
    {"02b347fdce531565010cebf5d8b4740dd1bf8e44", 0x6abb98, 0x6abc64, 0x6abea4},
};

void report(const char *value) {
  {
    std::lock_guard lock(statusMutex);
    status = value;
  }
  __android_log_print(ANDROID_LOG_INFO, kTag, "%s", value);
}

// Unity の追跡領域は 4 GiB ごとに 5 枠しかなく、Scudo では少量の確保でも枠を超え得る。
// 枠内のポインタは従来どおり追跡し、あふれた分だけ別の集合で解放まで管理する。
bool fitsOriginalTracker(void *owner, uintptr_t address) {
  uint32_t prefix = address >> 32;
  if (prefix == 0) {
    return true;
  }
  auto *bytes = static_cast<unsigned char *>(owner);
  for (size_t slot = 0; slot < 5; ++slot) {
    uint32_t nativePrefix;
    uintptr_t table;
    std::memcpy(&nativePrefix, bytes + 0xb0 + slot * 16, sizeof(nativePrefix));
    std::memcpy(&table, bytes + 0xb8 + slot * 16, sizeof(table));
    if (nativePrefix == prefix || table == 0) {
      return true;
    }
  }
  return false;
}

bool contains(void *owner, uintptr_t address) {
  std::lock_guard lock(trackingMutex);
  return overflow.contains(owner, address) || originalContains(owner, address);
}

bool insert(void *owner, uintptr_t address) {
  std::lock_guard lock(trackingMutex);
  if (overflow.contains(owner, address)) {
    return true;
  }
  if (fitsOriginalTracker(owner, address)) {
    return originalInsert(owner, address);
  }
  overflow.insert(owner, address);
  return true;
}

bool erase(void *owner, uintptr_t address) {
  std::lock_guard lock(trackingMutex);
  if (overflow.erase(owner, address)) {
    return true;
  }
  return originalErase(owner, address);
}

int inspectLibrary(dl_phdr_info *info, size_t, void *) {
  if (!info->dlpi_name || !std::string_view(info->dlpi_name).ends_with("/libunity.so")) {
    return 0;
  }
  std::string id = buildId(*info);
  const Profile *match = nullptr;
  for (const auto &profile : kProfiles) {
    if (id == profile.buildId) {
      match = &profile;
    }
  }
  if (!match) {
    report("unsupported_engine");
    return 1;
  }
  const uintptr_t offsets[] = {match->contains, match->insert, match->erase};
  // 書き換え前に ELF の識別情報と各関数の先頭命令を照合する。
  constexpr uint32_t signatures[][4] = {
      {0xd360fc28, 0x340002a8, 0xaa1f03ea, 0x9102c00b},
      {0xd10243ff, 0xa90563f9, 0xa9065bf7, 0xa90753f5},
      {0xd10243ff, 0xf9002bf8, 0xa9065bf7, 0xa90753f5},
  };
  void *targets[3];
  void *replacements[] = {reinterpret_cast<void *>(contains), reinterpret_cast<void *>(insert),
                          reinterpret_cast<void *>(erase)};
  void **backups[] = {reinterpret_cast<void **>(&originalContains),
                      reinterpret_cast<void **>(&originalInsert),
                      reinterpret_cast<void **>(&originalErase)};
  for (size_t i = 0; i < 3; ++i) {
    if (!executableRange(*info, offsets[i], sizeof(signatures[i]))) {
      report("signature_mismatch");
      return 1;
    }
    targets[i] = reinterpret_cast<void *>(info->dlpi_addr + offsets[i]);
    if (std::memcmp(targets[i], signatures[i], sizeof(signatures[i])) != 0) {
      report("signature_mismatch");
      return 1;
    }
  }
  size_t done = 0;
  for (; done < 3; ++done) {
    if (installHook(targets[done], replacements[done], backups[done]) != 0) {
      break;
    }
  }
  if (done != 3) {
    while (done > 0) {
      removeHook(targets[--done]);
    }
    report("hook_failed");
    return 1;
  }
  report("active");
  return 1;
}

// 呼び出し元のスレッドを必要な場合だけ接続し、Java の実行中はロックを保持しない。
void notifyTerminal() {
  JavaVM *vm;
  {
    std::lock_guard lock(statusMutex);
    if (!terminalCallback) return;
    vm = callbackVm;
  }
  JNIEnv *env = nullptr;
  const jint result = vm->GetEnv(reinterpret_cast<void **>(&env), JNI_VERSION_1_6);
  const bool detached = result == JNI_EDETACHED;
  if (detached && vm->AttachCurrentThread(&env, nullptr) != JNI_OK) return;
  if (!env) return;
  jobject callback;
  jmethodID method;
  {
    std::lock_guard lock(statusMutex);
    callback = std::exchange(terminalCallback, nullptr);
    method = runCallback;
  }
  if (callback) {
    if (!env->ExceptionCheck()) {
      env->CallVoidMethod(callback, method);
      if (env->ExceptionCheck()) {
        env->ExceptionClear();
        __android_log_print(ANDROID_LOG_WARN, kTag, "Unity status callback failed");
      }
    }
    env->DeleteGlobalRef(callback);
  }
  if (detached) vm->DetachCurrentThread();
}

void libraryLoaded(const char *name, void *handle) {
  if (!enabled.load() || !name) return;
  legacy::sekai::libraryLoaded(name, handle);
  legacy::sekai::life::libraryLoaded(name, handle);
  legacy::sekai::flow::libraryLoaded(name, handle);
  legacy::sekai::ready::libraryLoaded(name, handle);
  if (legacy::shouldHookGrpc(enabled.load(), name)) {
    std::lock_guard hookLock(grpcHookMutex);
    if (!enabled.load() || grpcHooks.state.load() != legacy::GrpcState::Idle) return;
    {
      std::lock_guard dataLock(grpcDataMutex);
      if (grpcExtraRoot.empty()) return;
    }
    grpcHooks.install(installHook, removeHook,
                      dlsym(handle, "grpcsharp_ssl_credentials_create"),
                      dlsym(handle, "grpcsharp_override_default_ssl_roots"),
                      reinterpret_cast<void *>(createGrpcCredentials),
                      reinterpret_cast<void *>(overrideGrpcRoots));
    if (grpcHooks.state.load() != legacy::GrpcState::Active) {
      const bool failed = grpcHooks.state.load() == legacy::GrpcState::RollbackFailed;
      __android_log_print(ANDROID_LOG_ERROR, kTag, "D4U gRPC CA hook failed, rollback failed=%d", failed);
    }
    return;
  }
  unityLoad.handle(name, [] {
    return enabled.load() && dl_iterate_phdr(inspectLibrary, nullptr) != 0;
  }, notifyTerminal);
}
} // 無名名前空間

extern "C" [[gnu::visibility("default"), gnu::used]]
LibraryLoaded native_init(const NativeApi *api) {
  if (!api || (api->version != 1 && api->version != 2) || !api->hook || !api->unhook) {
    return nullptr;
  }
  installHook = api->hook;
  removeHook = api->unhook;
  legacy::sekai::setHookApi(api->hook);
  legacy::sekai::life::setHookApi(api->hook);
  legacy::sekai::flow::setHookApi(api->hook, api->unhook);
  legacy::sekai::ready::setHookApi(api->hook, api->unhook);
  report("ready");
  return libraryLoaded;
}

extern "C" JNIEXPORT void JNICALL
Java_net_ryuya_1dev_legacygametools_nativebridge_NativeBindings_configure(
    JNIEnv *env, jclass, jboolean value, jobject callback) {
  JavaVM *vm = nullptr;
  jmethodID method = nullptr;
  jobject reference = nullptr;
  if (value && callback) {
    if (env->GetJavaVM(&vm) != JNI_OK) return;
    jclass type = env->GetObjectClass(callback);
    if (!type) return;
    method = env->GetMethodID(type, "run", "()V");
    env->DeleteLocalRef(type);
    if (!method) return;
    reference = env->NewGlobalRef(callback);
    if (!reference) return;
  }
  {
    std::lock_guard lock(statusMutex);
    if (terminalCallback) env->DeleteGlobalRef(terminalCallback);
    terminalCallback = reference;
    runCallback = method;
    callbackVm = vm;
    enabled.store(value);
  }
  if (!value) report("disabled");
}

extern "C" JNIEXPORT void JNICALL
Java_net_ryuya_1dev_legacygametools_nativebridge_NativeBindings_configureGrpcCa(JNIEnv *env, jclass, jstring path) {
  if (!enabled.load() || !path) return;
  const char *filename = env->GetStringUTFChars(path, nullptr);
  if (!filename) return;
  std::ifstream file(filename);
  std::string pem((std::istreambuf_iterator<char>(file)), std::istreambuf_iterator<char>());
  env->ReleaseStringUTFChars(path, filename);
  if (pem.find("-----BEGIN CERTIFICATE-----") != std::string::npos && pem.size() < 65536) {
    {
      std::lock_guard lock(grpcDataMutex);
      grpcExtraRoot = std::move(pem);
    }
    __android_log_print(ANDROID_LOG_INFO, kTag, "D4U local gRPC CA configured");
  }
}

extern "C" JNIEXPORT jstring JNICALL
Java_net_ryuya_1dev_legacygametools_nativebridge_NativeBindings_nativeStatus(JNIEnv *env, jclass) {
  std::lock_guard lock(statusMutex);
  return env->NewStringUTF(status.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_net_ryuya_1dev_legacygametools_nativebridge_NativeBindings_configureSekaiBpm(JNIEnv *, jclass, jboolean allowed) {
  legacy::sekai::configure(allowed);
}

extern "C" JNIEXPORT void JNICALL
Java_net_ryuya_1dev_legacygametools_nativebridge_NativeBindings_configureSekaiLife(JNIEnv *, jclass, jboolean enabled) {
  legacy::sekai::life::configure(enabled);
}

extern "C" JNIEXPORT void JNICALL
Java_net_ryuya_1dev_legacygametools_nativebridge_NativeBindings_configureSekaiFlow(
    JNIEnv *, jclass, jboolean titleTap, jboolean fastTransition) {
  legacy::sekai::flow::configure(titleTap, fastTransition);
  legacy::sekai::ready::configure(fastTransition);
}

extern "C" JNIEXPORT void JNICALL
Java_net_ryuya_1dev_legacygametools_nativebridge_NativeBindings_setSekaiFocused(JNIEnv *, jclass, jboolean focused) {
  legacy::sekai::flow::setFocused(focused);
}
