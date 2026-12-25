#include "../app/src/main/cpp/FlowHooks.h"
#include <cassert>
#include <vector>

namespace {
int targets[7];
std::vector<int> installed, removed;
int failIndex = -1;

int install(void *target, void *, void **) {
  const int index = static_cast<int *>(target) - targets;
  if (index == failIndex) return -1;
  installed.push_back(index);
  return 0;
}
int removeHook(void *target) {
  removed.push_back(static_cast<int *>(target) - targets);
  return 0;
}
} // 無名名前空間

int main() {
  using namespace legacy::sekai::flow;
  FlowHooks hooks{};
  for (int i = 0; i < 6; ++i) hooks.title[i].target = &targets[i];
  hooks.fade[0].target = &targets[6];
  for (bool title : {false, true}) {
    for (bool fade : {false, true}) {
      installed.clear();
      const auto result = hooks.install(title, fade, install, removeHook);
      assert(result.title == title && result.fade == fade);
      std::vector<int> expected;
      if (title) expected = {0, 1, 2, 3, 4, 5};
      if (fade) expected.push_back(6);
      assert(installed == expected && removed.empty());
    }
  }
  failIndex = 2;
  installed.clear();
  const auto fadeOnly = hooks.install(true, true, install, removeHook);
  assert(!fadeOnly.title && fadeOnly.fade);
  assert((removed == std::vector<int>{1, 0} && installed == std::vector<int>{0, 1, 6}));
  failIndex = 6;
  removed.clear();
  const auto titleOnly = hooks.install(true, true, install, removeHook);
  assert(titleOnly.title && !titleOnly.fade && removed.empty());
}
