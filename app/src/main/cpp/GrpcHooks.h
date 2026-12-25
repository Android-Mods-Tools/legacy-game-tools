#pragma once

#include "NativeHookApi.h"
#include <atomic>
#include <string_view>

namespace legacy {
using GrpcCreateCredentials = void *(*)(const char *, const char *, const char *);
using OverrideRoots = void (*)(const char *);

constexpr bool shouldHookGrpc(bool enabled, const char *name) {
  return enabled && name && std::string_view(name).ends_with("libgrpc_csharp_ext.so");
}

enum class GrpcState { Idle, Active, Failed, RollbackFailed };

struct GrpcHooks {
  std::atomic<GrpcCreateCredentials> originalGrpcCreateCredentials{nullptr};
  std::atomic<OverrideRoots> originalOverrideRoots{nullptr};
  std::atomic<GrpcState> state{GrpcState::Idle};

  // 登録側は直列化し、コールバックへは元関数を公開してから有効状態を伝える。
  void install(InstallHook hook, RemoveHook unhook, void *credentials, void *roots,
               void *createReplacement, void *rootsReplacement) {
    if (state.load() != GrpcState::Idle) return;
    void *backup = nullptr;
    if (!roots || (credentials && hook(credentials, createReplacement, &backup) != 0)) {
      state.store(GrpcState::Failed);
      return;
    }
    originalGrpcCreateCredentials.store(reinterpret_cast<GrpcCreateCredentials>(backup));
    backup = nullptr;
    if (hook(roots, rootsReplacement, &backup) != 0) {
      // 解除成功でも進行中の呼び出しは残り得る。元関数を消去せず再登録も行わない。
      const bool removed = !credentials || (unhook && unhook(credentials) == 0);
      state.store(removed ? GrpcState::Failed : GrpcState::RollbackFailed);
      return;
    }
    originalOverrideRoots.store(reinterpret_cast<OverrideRoots>(backup));
    state.store(GrpcState::Active);
  }
};
} // 名前空間 legacy
