[![Android](https://img.shields.io/badge/Android-Kotlin-7F77DD?style=flat)](https://developer.android.com/) [![Kotlin](https://img.shields.io/badge/Kotlin-2.2-7F52FF?logo=kotlin&logoColor=white&style=flat)](https://kotlinlang.org) [![CI](https://img.shields.io/github/actions/workflow/status/Syzygy-Hub/syzygy-core-android/ci.yml?label=ci&style=flat)](https://github.com/Syzygy-Hub/syzygy-core-android/actions/workflows/ci.yml) [![Version](https://img.shields.io/badge/version-3.5.7-D85A30?style=flat)](https://github.com/Syzygy-Hub/syzygy-core-android/releases) [![License](https://img.shields.io/badge/License-MIT-green?style=flat)](LICENSE)

<picture>
  <source media="(prefers-color-scheme: dark)" srcset="https://raw.githubusercontent.com/Syzygy-Hub/.github/main/brand/assets/banners/syzygy-banner-dark-1200.png">
  <img src="https://raw.githubusercontent.com/Syzygy-Hub/.github/main/brand/assets/banners/syzygy-banner-light-1200.png" alt="Syzygy" width="600">
</picture>

# syzygy-core-android

Core infrastructure modules for the Syzygy Android ecosystem — dependency injection, state management, event bus, logging, feature flags, navigation, validation, configuration, app lifecycle, and scheduling.

## About

syzygy-core-android is the infrastructure layer for Syzygy Android apps: dependency injection, state, events, logging, feature flags, navigation, validation, configuration, lifecycle tracking and scheduling. It builds on Foundation's contracts and depends on no other Syzygy layer. Use the modules you need; each one is plain in-memory code that you can construct and test on its own.

### Ecosystem

Part of the Syzygy cross-platform mobile ecosystem. See the [ecosystem architecture](https://github.com/Syzygy-Hub/.github/blob/main/engineering/architecture/syzygy-ecosystem.md).

## Platforms

| Platform | Min Version | Package Manager | Status |
|---|---|---|---|
| Android | Library: JVM 17; `lifecycle-android`: API 29+ | JitPack | ✅ Supported |

## Requirements

- JDK 17+
- Kotlin 2.2+
- `lifecycle-android`: Android API 29+ (`minSdk`)

### Dependencies

| Package | Version | Used by |
|---|---|---|
| [syzygy-foundation-android](https://github.com/Syzygy-Hub/syzygy-foundation-android) | 3.5.0 | Core: contracts, primitives and shared types |
| kotlinx-coroutines-core | 1.9.0 | Core: `Flow`, `StateFlow` and coroutines |
| androidx.lifecycle:lifecycle-process | 2.9.4 | `lifecycle-android` only |

## Installation

Add JitPack to your project-level `settings.gradle.kts`:

```kotlin
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
        maven { url = uri("https://jitpack.io") }
    }
}
```

Then add what you need:

```kotlin
dependencies {
    // Core only: plain Kotlin/JVM, also usable from Android
    implementation("com.github.Syzygy-Hub.syzygy-core-android:syzygy-core-android:3.5.7")

    // Android only: process lifecycle support (brings Core with it)
    implementation("com.github.Syzygy-Hub.syzygy-core-android:lifecycle-android:3.5.7")
}
```

`com.github.Syzygy-Hub:syzygy-core-android:3.5.7` pulls in both artifacts, so it works in Android modules only.

## Architecture

**Module structure:**

- `syzygy-core-android` — plain Kotlin/JVM library; a package per module
- `lifecycle-android` — Android library binding the lifecycle tracker to the process

**Depends on:** syzygy-foundation-android

**Used by:** apps, such as syzygy-base-android

## Modules

| Package | What it has |
|---|---|
| `di` | `Container`: singleton, transient and scoped lifetimes, child containers, cycle detection |
| `state` | `StateStore`: reducer-driven state exposed as `StateFlow`, with selectors |
| `eventbus` | `EventBus`: typed publish/subscribe with per-subscriber ordered delivery |
| `logging` | `Logger`, `LogDestination`, `ConsoleLogDestination` |
| `featureflags` | `FeatureFlag`, `InMemoryFeatureFlagProvider` with overrides |
| `navigation` | `Router` with route guards, `DeepLinkParser` |
| `validation` | Field validators and `ValidationPipeline` |
| `configuration` | `ConfigRegistry`: typed keys with per-environment values |
| `lifecycle` | `AppLifecycleTracker` and observers |
| `scheduling` | `CoroutineScheduler`, `Debouncer`, `Throttler` |
| `version` | `CoreVersion.current` |

### Errors

What Core throws is still a `ClassCastException` or `IllegalStateException`, and is also a Foundation `SyzygyError` with a `code` (`type_mismatch`, `not_registered` or `circular_dependency`).

### Clock

`Logger`, `CoroutineScheduler`, `Debouncer` and `Throttler` accept a Foundation `TimeProvider`; without one they use the system clock. With your own time provider, `CoroutineScheduler`, `Debouncer` and `Throttler` follow it: moving a manual clock forward runs what is due within about 10 ms of real time. A `Throttler` call runs when the interval has passed on the clock since the last run, or the clock has moved back.

### After dispose

As in 3.5.0, using something after `dispose` does not throw. A disposed `Container` has dropped its own instances and registrations, so `resolve` finds only what a parent has (otherwise `not_registered`), and you can register again. A disposed `StateStore` ignores `dispatch`, and its `select` flows complete. `EventBus` has no `dispose`; cancel its subscription tokens.

## Usage

### Dependency injection

```kotlin
import com.syzygyhub.core.di.Container
import com.syzygyhub.core.di.Lifetime
import com.syzygyhub.core.di.register
import com.syzygyhub.core.di.resolve

class ApiClient(val baseUrl: String)

suspend fun dependencyInjection() {
    val container = Container()
    container.register(Lifetime.SINGLETON) { ApiClient("https://api.example.com") }
    val client = container.resolve<ApiClient>()

    val screenScope = container.createChildContainer()
    screenScope.register(Lifetime.SCOPED) { StringBuilder(it.resolve<ApiClient>().baseUrl) }
    screenScope.resolve<StringBuilder>()
    screenScope.dispose()
}
```

A singleton is created once, with the container that registered it. A scoped type has one instance in each container that resolves it. Registering a type again replaces its factory and drops the cached instance.

### State and events

```kotlin
import com.syzygyhub.core.eventbus.EventBus
import com.syzygyhub.core.state.StateReducer
import com.syzygyhub.core.state.StateStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

data class UserLoggedIn(val userId: String)

fun stateAndEvents(scope: CoroutineScope) {
    val store = StateStore(0, StateReducer<Int, Int> { count, amount -> count + amount })
    scope.launch { store.select { it > 10 }.collect { isLarge -> println(isLarge) } }
    store.dispatch(5)

    val bus = EventBus(onHandlerError = { error, event -> println("$event failed: $error") })
    val token = bus.subscribe<UserLoggedIn> { event -> println(event.userId) }
    scope.launch { bus.events<UserLoggedIn>().collect { event -> println(event.userId) } }
    bus.publish(UserLoggedIn("42"))
    token.cancel()
    store.dispose()
}
```

Each subscriber gets events in publish order and none are dropped. Queues are unbounded, so keep handlers quick. `events()` starts receiving when collection starts.

### Navigation and deep links

```kotlin
import com.syzygyhub.core.navigation.DeepLinkParser
import com.syzygyhub.core.navigation.Route
import com.syzygyhub.core.navigation.RouteGuard
import com.syzygyhub.core.navigation.Router
import com.syzygyhub.core.navigation.SimpleRoute

fun navigation() {
    val router = Router()
    router.addGuard(
        object : RouteGuard {
            override fun canNavigate(to: Route) = to.path != "/admin"
        },
    )

    val parser = DeepLinkParser(ignoredHosts = listOf("open"))
    parser.register("/user/:id") { params -> SimpleRoute("/user/${params["id"]}", params) }

    // All three give /user/42
    parser.parse("https://example.com/user/42?ref=mail")
    parser.parse("myapp://user/42/")
    parser.parse("myapp://open/user/42")?.let { router.push(it) }
}
```

In a custom scheme URL the authority is the first path segment, unless it is listed in `ignoredHosts`. `http` and `https` hosts, queries and fragments are dropped, and each segment is percent-decoded. Path parameters are written `:name`; registering a pattern with `{name}` throws `IllegalArgumentException`.

### Configuration and feature flags

```kotlin
import com.syzygyhub.core.configuration.ConfigKey
import com.syzygyhub.core.configuration.ConfigRegistry
import com.syzygyhub.core.featureflags.FeatureFlag
import com.syzygyhub.core.featureflags.InMemoryFeatureFlagProvider
import com.syzygyhub.foundation.sharedtypes.SyzygyEnvironment

fun configuration() {
    val timeout = ConfigKey("timeout", 30)
    val proxy = ConfigKey<String?>("proxy", null)
    val config = ConfigRegistry(SyzygyEnvironment.PRODUCTION)
    config.set(timeout, 5, forEnvironment = SyzygyEnvironment.DEBUG)
    config.set(proxy, "http://localhost:8080")
    val seconds: Int = config.get(timeout)

    val darkMode = FeatureFlag("dark_mode", false)
    val flags = InMemoryFeatureFlagProvider()
    flags.setOverride(darkMode, true)
    val enabled: Boolean = flags.value(darkMode)
    println("$seconds $enabled")
}
```

Reading a value that does not fit the key's type throws a `ClassCastException` that names the key. Generic type arguments are not checked.

### Logging and validation

```kotlin
import com.syzygyhub.core.logging.ConsoleLogDestination
import com.syzygyhub.core.logging.Logger
import com.syzygyhub.core.validation.EmailValidator
import com.syzygyhub.core.validation.MaxLengthValidator
import com.syzygyhub.core.validation.RegexValidator
import com.syzygyhub.core.validation.ValidationMode
import com.syzygyhub.core.validation.ValidationPipeline
import com.syzygyhub.foundation.contracts.logging.LogLevel

fun loggingAndValidation() {
    val logger = Logger()
    logger.addDestination(ConsoleLogDestination(), minLevel = LogLevel.INFO)

    val email =
        ValidationPipeline(
            listOf(EmailValidator(), MaxLengthValidator(100), RegexValidator(".+@example\\.com", "Use your work address")),
            ValidationMode.COLLECT_ALL,
        )
    logger.log(LogLevel.INFO, "validated", mapOf("errors" to email.validate("a@b.co").errorMessages.toString()))
}
```

### Scheduling

```kotlin
import com.syzygyhub.core.scheduling.CoroutineScheduler
import com.syzygyhub.core.scheduling.Debouncer
import com.syzygyhub.core.scheduling.Throttler
import kotlinx.coroutines.CoroutineScope

fun scheduling(scope: CoroutineScope) {
    CoroutineScheduler(scope).schedule(1_000) { println("later") }.cancel()

    val search = Debouncer(300, scope)
    search.debounce { println("runs once typing pauses") }
    search.cancel()

    // Runs at once; further calls in the next second are dropped.
    val tap = Throttler(1_000, scope)
    tap.throttle { println("tapped") }
}
```

## Platform Notes

- Async pattern: coroutines; state is exposed as `StateFlow` and `Flow`
- The core artifact is plain Kotlin/JVM; the `lifecycle-android` artifact connects `AppLifecycleTracker` to the Android process lifecycle

### Android process lifecycle

```kotlin
import android.app.Application
import com.syzygyhub.core.lifecycle.AppLifecycleObserver
import com.syzygyhub.core.lifecycle.AppLifecycleState
import com.syzygyhub.core.lifecycle.AppLifecycleTracker
import com.syzygyhub.core.lifecycle.android.bindToProcessLifecycle

class App : Application() {
    val lifecycleTracker = AppLifecycleTracker()

    override fun onCreate() {
        super.onCreate()
        lifecycleTracker.addObserver(
            object : AppLifecycleObserver {
                override fun onLifecycleChange(state: AppLifecycleState) {
                    // ACTIVE, INACTIVE or BACKGROUND
                }
            },
        )
        lifecycleTracker.bindToProcessLifecycle()
    }
}
```

When bound in `Application.onCreate` no activity is visible yet, so observers see `BACKGROUND` and then `ACTIVE`.

## Contributing

Contributions are welcome. Please follow the [Syzygy engineering standards](https://github.com/Syzygy-Hub/.github/tree/main/engineering/standards) when submitting pull requests.

### Development Setup

Building this repository needs the Android SDK (`ANDROID_HOME`), for the `lifecycle-android` module.

## Releases

Releases follow a tag-based flow:

1. Create a `release/X.X.X` branch
2. Bump the version in `syzygy.yml`, `build.gradle.kts` (`syzygyVersion`) and the README badge and install lines, and update `CHANGELOG.md`
3. Open a PR to `main` and wait for CI to pass
4. Merge the PR
5. Push the tag: `git tag X.X.X` and `git push origin X.X.X`
6. CI validates the tag and creates the GitHub Release. JitPack builds from the tag.

See the [Syzygy Release Standard](https://github.com/Syzygy-Hub/.github/blob/main/engineering/standards/release-standard.md).

## License

MIT, [Ayush Kumar Sethi](https://github.com/aks5686). See [LICENSE](LICENSE).
