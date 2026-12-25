#include "../app/src/main/cpp/GrpcHooks.h"
#include <cassert>

namespace {
int installs = 0, removals = 0;
bool failRemoval = false, failRoots = false;
int credentialsTarget, rootsTarget;

void *original(const char *, const char *, const char *) { return &credentialsTarget; }
void overrideRoots(const char *) {}

int install(void *target, void *, void **backup) {
  ++installs;
  if (target == &credentialsTarget) {
    *backup = reinterpret_cast<void *>(original);
    return 0;
  }
  assert(target == &rootsTarget);
  if (failRoots) return -1;
  *backup = reinterpret_cast<void *>(overrideRoots);
  return 0;
}

int removeHook(void *target) {
  assert(target == &credentialsTarget);
  ++removals;
  return failRemoval ? -1 : 0;
}

void loaded(legacy::GrpcHooks &hooks, bool enabled) {
  if (legacy::shouldHookGrpc(enabled, "/lib/libgrpc_csharp_ext.so")) {
    hooks.install(install, removeHook, &credentialsTarget, &rootsTarget, nullptr, nullptr);
  }
}
} // 無名名前空間

int main() {
  using namespace legacy;
  GrpcHooks hooks;
  loaded(hooks, false);
  assert(installs == 0 && hooks.state == GrpcState::Idle);
  assert(!shouldHookGrpc(true, nullptr) && !shouldHookGrpc(true, "libunity.so"));
  loaded(hooks, true);
  assert(installs == 2 && hooks.state == GrpcState::Active && removals == 0);
  assert(hooks.originalOverrideRoots == overrideRoots);

  failRoots = true;
  for (bool fail : {false, true}) {
    failRemoval = fail;
    installs = removals = 0;
    GrpcHooks partial;
    loaded(partial, true);
    assert(partial.state == (fail ? GrpcState::RollbackFailed : GrpcState::Failed));
    assert(removals == 1 && installs == 2);
    // 解除の成否によらず、進行中のコールバックに必要な元関数を再登録で上書きしない。
    loaded(partial, true);
    assert(installs == 2 && partial.originalGrpcCreateCredentials == original);
    assert(partial.originalGrpcCreateCredentials.load()(nullptr, nullptr, nullptr) == &credentialsTarget);
  }
}
