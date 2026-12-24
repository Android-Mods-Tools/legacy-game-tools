# First-unlock startup boundary

The APK bundles `FirstUnlockGate` and the runtime kit’s `UnlockGate`. Hook registration stays separate from setup that requires credential-encrypted storage.

`FirstUnlockGate` runs setup synchronously if the user has already unlocked the device. Otherwise it registers once through `UnlockGate.whenUnlocked`. The kit handles unlock during registration, suppresses duplicate notifications and removes the receiver after delivery. Retiring the module generation cancels any pending registration. Locking the screen again does not repeat setup.

Deferred callbacks run outside the Xposed protective boundary. Their initialization exceptions are logged without crashing the host process; unsupported paths retain native behavior. Existing per-feature failure handling, cached misses, crash protection and scope restrictions are preserved. There are no polls, alarms, jobs, services or cross-app startup coordinators.

Before this change, CE-dependent startup could fail before the module’s credential-encrypted provider/cache became available, leaving a host inactive until its next process start. Existing app boot receivers waiting for unlock did not necessarily protect the independently injected host.

Unit tests cover immediate startup, waiting while locked, duplicate broadcasts, unlock during registration, synchronous signals and cancellation before a late notification.
