# Changelog

All notable changes to this project will be documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project adheres to [Semantic Versioning](https://semver.org/spec/v2.0.0.html).

## [Unreleased]

## [3.5.7] - 2026-12-31

### Added
- Errors Core throws are also Foundation `SyzygyError`s: `type_mismatch`, `not_registered` and `circular_dependency`. Their exception types and messages are unchanged
- `Logger`, `CoroutineScheduler`, `Debouncer` and `Throttler` accept a Foundation `TimeProvider`
- A test that deep link parsing of very long input stays fast

### Changed
- Requires Foundation 3.5.7.
- Built with Kotlin 2.4.21; apps on Kotlin 2.2 or later still compile
- With an app-supplied `TimeProvider`, `CoroutineScheduler`, `Debouncer` and `Throttler` follow that clock: it is read every 10 ms while something is waiting
- `Throttler` also runs a call when its clock has moved back since the last run

## [3.5.0] - 2026-12-25

### Added
- `lifecycle-android` artifact: `AppLifecycleTracker.bindToProcessLifecycle()` connects a tracker to `ProcessLifecycleOwner`
- `Container.dispose()`
- `EventBus.subscribe(handler)` returning a `SubscriptionToken`, and an `onHandlerError` hook
- `Debouncer.cancel()` and `StateStore.dispose()`
- `DeepLinkParser(ignoredHosts)`
- `AppLifecycleTracker(initialState)`
- `CoreVersion.current`, tested against `syzygy.yml`

### Changed
- **Breaking:** deep link patterns use `:name`; `{name}` throws `IllegalArgumentException`
- **Breaking:** in custom scheme URLs the authority is the first path segment (it was dropped)
- **Breaking:** `scoped` instances belong to the container that resolves them, also when the parent registered the type; scoped and transient factories receive that container
- **Breaking:** `EventBus.publish` returns nothing, and the `Flow` form of `subscribe` is now `events()`
- **Breaking:** `LogDestination.write` takes a non-null `timestamp`; `Logger.log` fills it in by default
- **Breaking:** `ConfigKey` and `FeatureFlag` record their value type; reading a mismatched value throws
- **Breaking:** `RegexValidator.pattern` is a `String`; a `String` pattern can be passed directly
- **Breaking:** Kotlin 2.2 or later is required
- Email validation accepts any `something@domain.tld` without whitespace, up to 254 code points; `strict` adds the local-part and dot checks
- Length validators count Unicode code points
- Foundation dependency updated to 3.5.0

### Fixed
- Concurrent resolves of one type no longer report a false circular dependency
- Real cycles are found across dispatcher changes and between concurrent resolutions instead of hanging
- A factory that fails or is cancelled no longer leaves a hanging entry or cancels other callers
- Registering a type again now drops the cached instance
- Deep links ignore the query, fragment and trailing slash, and are percent-decoded; the old pattern regex failed on Android devices
- `Router` stack operations are safe across threads
- `Throttler` drops calls within the interval instead of queueing them behind a slow action
- The event bus no longer drops events when a subscriber is slow
- Storing `null` in `ConfigRegistry` or the feature flag provider no longer throws
- Concurrent lifecycle transitions to one state notify once

### Migration from 3.0.0

**Deep links**

```kotlin
// Before
parser.register("/user/{id}") { route(it) } // matched myapp://host/user/42
// After
val parser = DeepLinkParser(ignoredHosts = listOf("host"))
parser.register("/user/:id") { route(it) }
```

**Scoped types.** A child no longer shares the parent's scoped instance. Use `Lifetime.SINGLETON` for one shared instance.

**Events**

```kotlin
// Before
bus.subscribe<UserEvent>().collect { handle(it) }
// After
bus.events<UserEvent>().collect { handle(it) }
// or
val token = bus.subscribe<UserEvent> { handle(it) }
```

**Log destinations** change `timestamp: SyzygyTimestamp?` to `timestamp: SyzygyTimestamp`.

**Config keys and flags** are written as before. Code that generically creates them needs a `reified` type parameter.

**Lifecycle wiring** that only handled `onStart`, `onPause` and `onStop` stayed `INACTIVE` after a pause and resume. Handle `onResume`, or use `lifecycle-android`.

**JitPack coordinates.** With two modules, `com.github.Syzygy-Hub:syzygy-core-android` now includes the Android library. JVM projects use `com.github.Syzygy-Hub.syzygy-core-android:syzygy-core-android`.

---

## [3.0.0] - 2026-10-05

### Changed
- CI migrated from inline workflow to Syzygy-Hub reusable workflow (`android-ci.yml`)
- Foundation dependency constraint updated to `>=3.0.0`

### Fixed
- Logger verbose TODO comments re-tagged to `TODO(Foundation-future)`
- Logger destination list changed to `CopyOnWriteArrayList` for thread safety
- CHANGELOG non-standard section headers corrected

---

## [1.2.0] - 2026-09-18

### Changed
- `DI Container` fully rewritten for thread safety: `ConcurrentHashMap` registrations, double-checked locking for singletons, `ThreadLocal` cycle detection; Container reset (`resetRegistrations()`) uses `synchronized` for atomic clearing of registrations, singleton instances, and scoped instances
- `LogLevel` now re-exported from Foundation — local duplicate removed
- Foundation dependency updated to 1.2.0

### Added
- Added 3 concurrency tests for Container (concurrent registration, concurrent singleton resolve, concurrent resolve + reset)

## [1.1.0] - 2026-09-11

### Fixed

- **FIX 1** — StateStore: replaced read-modify-write `_state.value = reducer(...)` with `_state.update { }` for atomic state transitions under concurrent dispatch
- **FIX 4** — Container: moved circular-dependency resolving-set check and add into an atomic operation (ConcurrentHashMap) to prevent two concurrent callers both passing the guard simultaneously
- **FIX 5** — Debouncer: marked `job` field `@Volatile` to prevent cross-coroutine write races
- **FIX 6** — FeatureFlagProvider, ConfigRegistry: replaced `mutableMapOf()` with `ConcurrentHashMap`; AppLifecycleTracker, Router: replaced `mutableListOf()` with `CopyOnWriteArrayList`
- **FIX 7** — LogDestination.write() signature extended with `timestamp: SyzygyTimestamp?` and `error: Throwable?` parameters (defaulted for backward compatibility); ConsoleLogDestination and Logger bridge updated to forward both fields
- **FIX 9** — Throttler: clock injected via `clock: () -> Long` parameter (defaults to `System::currentTimeMillis`) to allow deterministic testing
- **FIX 12** — EventBus: added KDoc documenting 64-event buffer limit; `tryEmit()` returning false now emits a warning via stderr
- **FIX 20** — EmailValidator: added KDoc noting heuristic pattern and non-RFC-5321 compliance
- **FIX 22** — FeatureFlagProvider and ConfigRegistry: unchecked casts now wrapped with try-catch that rethrows a descriptive ClassCastException

### Tests added

- StateStore: concurrent dispatch test (FIX 1)
- Throttler: fake-clock throttle test and post-cooldown execution test (FIX 9 / FIX 23)
- Container: scoped-through-parent documentation + two new scoped tests (FIX 16)
- MaxLengthValidator: under-max, exact-max, and over-max boundary tests (FIX 18)
- Logger: Foundation LogEntry bridge tests — all 5 log levels, metadata, timestamp, and error forwarding (FIX 8)

## [1.0.0] - 2026-09-05

### Added

- DI container with singleton, transient, and scoped lifetimes
- Reactive state stores with StateFlow, reducers, and selectors
- Typed event bus with scoped subscriptions and async dispatch
- Logger with log levels, formatters, and pluggable destinations
- Feature flag provider with evaluation rules, local overrides, and A/B variants
- Navigation router with deep link parsing and route guards
- Composable validation pipeline with built-in rules
- Configuration registry with environment-based switching
- App lifecycle tracker with lifecycle-aware scoping
- Scheduling utilities — debounce, throttle, delayed execution, cancellable timers

[Unreleased]: https://github.com/Syzygy-Hub/syzygy-core-android/compare/3.5.7...HEAD
[3.5.7]: https://github.com/Syzygy-Hub/syzygy-core-android/compare/3.5.0...3.5.7
[3.5.0]: https://github.com/Syzygy-Hub/syzygy-core-android/compare/3.0.0...3.5.0
[3.0.0]: https://github.com/Syzygy-Hub/syzygy-core-android/compare/1.2.0...3.0.0
[1.2.0]: https://github.com/Syzygy-Hub/syzygy-core-android/compare/1.1.0...1.2.0
[1.1.0]: https://github.com/Syzygy-Hub/syzygy-core-android/compare/1.0.0...1.1.0
[1.0.0]: https://github.com/Syzygy-Hub/syzygy-core-android/releases/tag/1.0.0
