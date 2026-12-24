#include "OverflowTracker.h"
#include "ElfIdentity.h"
#include "NativeHookApi.h"
#include "SekaiBpmHook.h"
#include "SekaiLifeHook.h"
#include "SekaiFlowHook.h"
#include "SekaiReadyHook.h"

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
std::atomic<bool> installed{false};
std::mutex unityInstallMutex;
std::mutex trackingMutex, statusMutex;
OverflowTracker overflow;
std::string status = "waiting";
// 登録側だけが grpcHookMutex の内側で短時間取得する。フックの登録・解除中は保持しない。
std::mutex grpcDataMutex;
std::string grpcExtraRoot;
std::string grpcCombinedRoots;
using OverrideRoots = void (*)(const char *);
OverrideRoots originalOverrideRoots = nullptr;
using GrpcCreateCredentials = void *(*)(const char *, const char *, const char *);
GrpcCreateCredentials originalGrpcCreateCredentials = nullptr;
std::atomic<bool> grpcHookInstalled{false};
std::mutex grpcHookMutex;

// 既定のルート証明書に設定済みのローカル CA だけを追加し、証明書とホスト名の検証は維持する。
void overrideGrpcRoots(const char *roots) {
  std::string combined;
  {
    std::lock_guard lock(grpcDataMutex);
    combined = std::string(roots ? roots : "") + "\n" + grpcExtraRoot + "\n";
    grpcCombinedRoots = combined;
  }
  // 元の関数から再入しても、呼び出し中の文字列は書き換わらない。
  originalOverrideRoots(combined.c_str());
  __android_log_print(ANDROID_LOG_INFO, kTag, "D4U local gRPC CA added");
}

void *createGrpcCredentials(const char *roots, const char *cert, const char *key) {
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
  return originalGrpcCreateCredentials(hasRoots ? combined.c_str() : nullptr, cert, key);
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
  if (!info->dlpi_name || !std::string(info->dlpi_name).ends_with("/libunity.so")) {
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
  installed = true;
  report("active");
  return 1;
}

void libraryLoaded(const char *name, void *handle) {
  legacy::sekai::libraryLoaded(name, handle);
  legacy::sekai::life::libraryLoaded(name, handle);
  legacy::sekai::flow::libraryLoaded(name, handle);
  legacy::sekai::ready::libraryLoaded(name, handle);
  if (name && !grpcHookInstalled.load() && std::string_view(name).ends_with("libgrpc_csharp_ext.so")) {
    std::lock_guard hookLock(grpcHookMutex);
    if (grpcHookInstalled.load()) return;
    bool hasExtraRoot;
    {
      std::lock_guard dataLock(grpcDataMutex);
      hasExtraRoot = !grpcExtraRoot.empty();
    }
    if (!hasExtraRoot) return;
    void *credentialsTarget = dlsym(handle, "grpcsharp_ssl_credentials_create");
    bool credentialsHooked = false;
    if (credentialsTarget) {
      const int rc = installHook(credentialsTarget, reinterpret_cast<void *>(createGrpcCredentials),
                                 reinterpret_cast<void **>(&originalGrpcCreateCredentials));
      credentialsHooked = rc == 0;
      __android_log_print(ANDROID_LOG_INFO, kTag, "D4U credentials hook=%d", rc);
    }
    void *target = dlsym(handle, "grpcsharp_override_default_ssl_roots");
    if (!target || installHook(target, reinterpret_cast<void *>(overrideGrpcRoots),
                               reinterpret_cast<void **>(&originalOverrideRoots)) != 0) {
      if (credentialsHooked && removeHook) {
        removeHook(credentialsTarget);
      }
      originalGrpcCreateCredentials = nullptr;
      __android_log_print(ANDROID_LOG_ERROR, kTag, "D4U gRPC CA hook failed");
      return;
    }
    grpcHookInstalled.store(true);
  }
  if (!enabled.load() || installed.load() || !name || !std::string_view(name).ends_with("libunity.so")) {
    return;
  }
  std::lock_guard lock(unityInstallMutex);
  if (!enabled.load() || installed.load()) return;
  dl_iterate_phdr(inspectLibrary, nullptr);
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
Java_net_ryuya_1dev_legacygametools_nativebridge_NativeBindings_configure(JNIEnv *, jclass, jboolean value) {
  enabled = value;
  if (!enabled) {
    report("disabled");
  }
}

extern "C" JNIEXPORT void JNICALL
Java_net_ryuya_1dev_legacygametools_nativebridge_NativeBindings_configureGrpcCa(JNIEnv *env, jclass, jstring path) {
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
