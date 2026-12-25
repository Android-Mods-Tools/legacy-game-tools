#pragma once

#include "NativeHookApi.h"
#include <cstddef>

namespace legacy::sekai::flow {
struct Hook {
  void *target;
  void *replacement;
  void **original;
};

template <std::size_t Count>
bool installGroup(const Hook (&hooks)[Count], InstallHook install, RemoveHook remove) {
  for (std::size_t index = 0; index < Count; ++index) {
    const auto &hook = hooks[index];
    if (install(hook.target, hook.replacement, hook.original) != 0) {
      while (index > 0) remove(hooks[--index].target);
      return false;
    }
  }
  return true;
}

struct FlowHooks {
  Hook title[6];
  Hook fade[1];

  // 一方の機能が未対応または登録失敗でも、もう一方は独立して利用できる。
  struct Result {
    bool title;
    bool fade;
  };

  Result install(bool titleTap, bool fastTransition, InstallHook hook, RemoveHook unhook) const {
    return {titleTap && installGroup(title, hook, unhook),
            fastTransition && installGroup(fade, hook, unhook)};
  }
};
} // 名前空間 legacy::sekai::flow
