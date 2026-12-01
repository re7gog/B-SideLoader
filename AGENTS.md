# AGENTS.md

Repository instructions for Codex, Claude Code, Gemini CLI, and Antigravity. Codex and Antigravity
read this file directly; Claude Code imports it through `CLAUDE.md`; Gemini CLI reads it via
`.gemini/settings.json`. Edit shared guidance here (keep under 24 KB so Antigravity loads it in
full).

## Project

B-SideLoader is an Android app (Kotlin + Jetpack Compose) that finds, installs and auto-updates
APKs published on **GitHub releases** and in **Telegram channels** — an Obtainium-like app store.
It can also install a local APK. Targets Android 8.0+ (`minSdk 26`), `compileSdk`/`targetSdk` 37.
More sources may be added later; the architecture is built for that (see *Adding a source*).

Use `ast-index` first for code symbol searches, including delegated searches. Read
[the search rules](.agents/rules/ast-index.md) before searching for command examples and
text-search exceptions. Antigravity loads that file as an `always_on` rule; Claude Code imports it
via `CLAUDE.md` and enforces it with a PreToolUse hook; Codex and Gemini CLI follow it directly.

## Build & run

Gradle wrapper (`./gradlew` / `gradlew.bat`), version catalog at `gradle/libs.versions.toml` — add
or bump dependencies **there**, referenced as `libs.*` aliases.

```bash
./gradlew assembleDebug                       # debug APK (per-ABI splits + universal)
./gradlew :app:assembleDev                    # release candidate as dev.re7gog.b_sideloader.dev
./gradlew :app:testDebugUnitTest              # every automated test: JVM + Robolectric, no device
./gradlew :app:assembleRelease                # runs R8; needs the release keystore env vars
./gradlew :app:minifyReleaseWithR8            # the release R8 pass without signing (no keystore)
./gradlew lint                                # every check on, every warning fatal — must pass
./gradlew installDebug                        # the user's command, see below — never run it
```

Two modules: `:app` and `:tdlib` (Telegram native wrapper — see below).

### Build types

| | `debug` | `dev` | `release` |
|---|---|---|---|
| Package | `dev.re7gog.b_sideloader` | `dev.re7gog.b_sideloader.dev` | `dev.re7gog.b_sideloader` |
| R8 / shrinking | off | on | on |
| LeakCanary, HTTP logging (`src/debug`) | yes | no | no |
| Signed with | debug key | debug key | release keystore (CI) |
| Tracks its own releases (`TRACKS_ITSELF`) | yes | no | yes |

`dev` is `release` with a package suffix (`initWith`): it installs beside the published app with its
own data, labelled "B-SideLoader Dev" with an amber icon (`app/src/dev/res`), so release-mode
features (including AI) can be tested on-device. It claims no release tag and seeds no self row
(`SelfAppSeed`). The suffix is safe because Shizuku uses `${applicationId}.shizuku` and install
result `PendingIntent`s name their receiver explicitly.

### Lint

Both modules enable all lint checks (`checkAllWarnings`, test sources included, plus Slack Compose
rules via `lintChecks`) with `warningsAsErrors` and no baseline. CI runs `./gradlew lint` before
release builds. Project-wide exceptions live in root `lint.xml` with reasons; one-off suppressions
go next to the code (`@Suppress("Id")`, `tools:ignore="Id"`). Fix new findings rather than
suppressing unless it is a documented false positive.

### Devices, the emulator and manual testing

**Never use an Android emulator — do not create, start or run anything on one — and never
install or run the app on a device yourself.** The developer tests on their own physical phone;
`installDebug`, `connectedDebugAndroidTest`, `adb` and all emulator/AVD tooling are theirs to run.

Verify locally with `assembleDebug`, `assembleRelease`, `testDebugUnitTest` (includes Robolectric),
and `lint`. For hardware-only checks (install/update/uninstall, Shizuku/Dhizuku, OEM background
behaviour, notifications, LeakCanary), tell the user exactly what to test by hand.

### LeakCanary

Debug builds include LeakCanary (`debugImplementation` in `app/build.gradle.kts`, auto-installed
via ContentProvider; adds a "Leaks" launcher icon). Release builds exclude it — verify with
`./gradlew :app:dependencies --configuration releaseRuntimeClasspath` if a dependency change could
leak it in. Leak traces only appear on-device, so ask the user for them.

### Required secrets

Telegram needs API credentials from <https://my.telegram.org/apps>, obfuscated at native compile
time. Put `ID_SECRET`, `MASK_SECRET`, `HASH_SECRET` in `local.properties` (or CI env vars);
`tdlib/build.gradle.kts` `getSecret()` passes them to `tdlib/src/main/cpp/native-lib.cpp`, exposed
via `org.drinkless.tdlib.Secrets`. Never hardcode them. `local.properties` also holds `sdk.dir`
(git-ignored). IDE tip: set `idea.max.intellisense.filesize=5000` (`TdApi.java` is ~4.8 MB).

## Architecture

Clean-ish layering inside a single module, with Hilt DI throughout. Package root
`dev.re7gog.b_sideloader`. **Dependencies point inwards**: `ui` -> `domain` <- `data`. The domain
layer has no Android, Room, Retrofit or TDLib imports; check that before adding one.

```
core/       coroutines/  DispatcherProvider, cancellation-safe runCatching
            log/         Logger seam (debug-only chatter compiled behind a lambda)

domain/     model/       TrackedApp, AppSource, UpdateCandidate, InstallProgress, AppSettings...
            error/       AppError - the closed hierarchy every failure maps to
            repository/  AppsRepository, GithubRepository, TelegramRepository, Settings/Secrets
            installer/   InstallerGateway, PackageInspector, ApkStagingArea
            background/  BackgroundWorkScheduler, BackgroundRestrictions, BackgroundHealth
            device/      DeviceInfo
            selection/   NameMatcher, AbiMatcher, Github/TelegramApkSelector, TargetSelector
                         (pure, unit-tested)
            ai/          LanguageModelGateway - the one port to Gemini Nano or a cloud model
            suggestion/  ExampleFilterDeriver, ProposalVerifier, FilterPrompt (pure)
            usecase/     ObserveTrackedApps, ResolveUpdate, InstallApp, RunUpdateSweep, ...

data/       local/       Room database, DAO, entities  (+ exported schemas in app/schemas)
            remote/      Retrofit GithubApi, DTOs, mappers, OkHttp interceptors
            telegram/    TdlibClient (JNI -> coroutines) + TelegramRepositoryImpl + mappers
            installer/   session/ and privileged/ backends, event bus, staging, gateway
            background/  WorkManager scheduler, worker, monitor service, notifications, OEM quirks
            settings/    DataStore-backed settings
            encrypt/     Keystore AES-GCM + SecureSecretsRepository
            ai/          Gemini Nano (ML Kit Prompt API), OpenAI/Anthropic/Gemini over OkHttp
            mapper/      entity <-> domain
            error/       Throwable -> AppError
            device/      AndroidDeviceInfo
            di/          Hilt modules (+ src/debug for debug-only bindings)

ui/         BSideLoaderApp.kt      navigation-suite shell + Nav3 entryProvider
            navigation/            NavKeys, NavigationState, Navigator
            common/                component/ text/ error/ permission/ util/  (shared widgets)
            feature/<name>/        Screen + ViewModel + UiState per feature
            theme/
```

### Rules that keep the layering honest

1. **The domain owns the models.** Room entities, DTOs and `TdApi` types never leave `data`; each
   has a mapper in `data/mapper` or `data/*/mapper`. UI-shaped state lives with its feature.
2. **Failures are values of one type.** Data-layer code translates its exceptions to `AppError`
   (`data/error/ThrowableToAppError.kt`, `apiCall { }`); the UI turns an `AppError` into text in
   `ui/common/error/AppErrorText.kt`, which is exhaustive — add a case there when you add one to
   `AppError`.
3. **Cancellation is never swallowed.** Use `runCatchingCancellable` / `suspendRunCatching` from
   `core/coroutines`, or rethrow via `Throwable.rethrowIfCancellation()`. A bare
   `catch (e: Exception)` around suspending code is a bug.
4. **No `Dispatchers.X` outside `DefaultDispatcherProvider`.** Inject `DispatcherProvider`.
5. **No `Context` in a ViewModel.** Produce `UiText` and resolve it in the composable.
6. **UI state is immutable.** `@Immutable data class` + `ImmutableList` (kotlinx-collections-
   immutable) so Compose can skip recomposition.
7. **Selection logic is pure.** Anything deciding *which* APK wins goes in `domain/selection`, so
   the details-screen preview and the background sweep run the exact same code.

### Key flows

- **Update resolution.** `ResolveUpdateUseCase` fetches raw releases/messages and passes them to
  the `domain/selection` selector. Its `groups` applies app filters and yields one `CandidateGroup`
  per release or Telegram message/album with every APK flagged by the APK filter; `TargetSelector`
  picks the newest group with a file `AbiMatcher` says runs here. Details (`ListUpdateCandidatesUseCase`)
  uses the same `TargetSelector`, so the highlighted file matches what updates install.
  `UpdateCheck.status` compares the winner with the installed version.
- **Install.** `InstallAppUseCase` downloads (`InstallerGateway.download`), installs
  (`installDownloaded`), discards the file, and persists the app on success in one flow.
  `InstallScheduler` (domain, `@Singleton`) separates download and install slots: each source gets
  1 download slot (or `MAX_PARALLEL_DOWNLOADS_PER_SOURCE` with `AppSettings.parallelUpdates`), so
  GitHub and Telegram download side by side; installs run one at a time, with B-SideLoader's own
  last (process replacement) and manual installs sharing the slot. HTTP downloads land in
  `cacheDir/downloads` (`HttpApkSource`), Telegram ones in TDLib's store. `InstallerGatewayImpl`
  picks `SessionApkInstaller` (standard `PackageInstaller`) or `PrivilegedApkInstaller`
  (Shizuku/Sui/Dhizuku via `hidden-api-bypass` + `refine`) per call from settings. Results match by
  request id via `InstallEventBus`; sessions are abandoned on failure and cancellation.
  **Confirmation policy.** Standard silent updates require `UserActionPolicy` (Android 12+,
  `UPDATE_PACKAGES_WITHOUT_USER_ACTION`, installs allowed, and this app or an app it installed /
  owns updates of; APK target SDK also matters post-download). Only `interactive` (user-initiated)
  installs show system confirmation: `SessionApkInstaller` waits for visibility (`AppVisibility`),
  re-prompts on return if unanswered, and drops after `UNANSWERED_TIMEOUT`. Non-interactive
  installs check `InstallerGateway.requiresConfirmation` before downloading and abandon commits
  that prompt anyway, returning `InstallOutcome.NeedsConfirmation` (not an error).
  **Pre-approval** (Android 14+): interactive installs ask `InstallerGateway.openPreapprovalSession`
  before downloading and request approval alongside the download, one dialog at a time
  (`InstallScheduler.approval`), when `PreapprovalPolicy` applies (standard installer, installed
  app owned by another installer; `SessionPreapprover` sends the installed label/icon). Approved ->
  silent commit; declined -> download cancelled (`AppInstallEvent.Declined`, no `InstallResult`);
  unavailable -> normal path. Sweeps never ask.
  All callers (apps list, details, sweep) go through `@Singleton` `InstallCoordinator` — never
  `InstallAppUseCase` directly. It prevents duplicate installs, publishes `installs` (keyed by
  `InstallKey` — row id or `Draft`) and unbuffered `results` (collect without suspending: entries
  leave `installs` only after every subscriber receives the result). Screens call `install()` (app
  scope); sweeps call `installAndAwait()` (cancellable by WorkManager, joins in-flight installs).
- **Filter suggestions.** The details "Suggest" sheet (`ui/feature/filtersuggestion`) proposes
  filters from a picked file, user words, or both. Example-only runs locally via
  `ExampleFilterDeriver` (distinguishing tokens, avoiding ABI markers unless necessary). Words go
  to `LanguageModelGateway` as flat JSON (`FilterPrompt`), verified against a one-shot
  `SourceSnapshot` by real selectors (`ProposalVerifier`), retrying with failure feedback up to
  `SuggestFiltersUseCase.MAX_ATTEMPTS`. Apply only edits the draft. `LanguageModelGatewayImpl`
  routes per call from `AppSettings.ai` (Off / OnDevice / ApiKey); keys live in
  `SecureSecretsRepository`. Cloud providers use `@AiHttpClient` (no GitHub interceptors) and raw
  JSON (`CloudProtocol`), no provider SDKs. Gemini Nano is foreground-only; never call it from
  background work with `AiMode.OnDevice`.
- **Background updates.** `SyncBackgroundWorkUseCase` reconciles `WorkManagerBackgroundScheduler`
  on app start, boot (`BootReceiver`), and settings changes. `Periodic` uses `UpdateCheckWorker`;
  `Persistent` uses `UpdateMonitorService` (`specialUse` FGS — `dataSync` is capped at ~6 h/day on
  Android 14+). `RunUpdateSweepUseCase` dispatches updates concurrently via `InstallCoordinator`,
  running B-SideLoader last; it isolates per-app failures while propagating cancellation. Uninstalled
  updates (`SweepReport.waiting`) post the "updates available" notification; tapping opens
  `MainActivity` and runs `InstallWaitingUpdatesUseCase` interactively.
- **Self-update.** `SelfAppSeed` seeds `SelfApp.source` (`re7gog/B-SideLoader`) in `onCreate` and
  migration 1 -> 2, except in `dev` builds (`BuildConfig.TRACKS_ITSELF` false). CI passes
  `RELEASE_TAG`, mapped by `app/build.gradle.kts` to `BuildConfig.RELEASE_TAG`, `versionName`, and
  a monotonic `versionCode` (`v1.2.3` -> `1020399`; pre-releases sort lower); release names match
  tags. Untracked local builds seed an empty version. Because self-install kills the process,
  `InstallAppUseCase` stores `PendingSelfUpdate` (row id + release name) beforehand, and
  `ReconcileSelfUpdateUseCase` reconciles it in the next process against `SelfUpdateStateRepository`:
  versionCode increased -> write release name; unchanged -> drop; no pending record but code
  changed -> write `BuildConfig.RELEASE_TAG`. Runs once per process before any app read (started in
  `Application.onCreate`, awaited by `BootReceiver` (`MY_PACKAGE_REPLACED`), lists, details, sweep,
  and self-install).
- **OEM background limits.** `AndroidBackgroundRestrictions` detects the ROM vendor and resolves
  only that vendor's existing autostart activities; the "Background reliability" screen renders a
  per-ROM checklist.
- **Secrets.** `EncryptionManager` (AES-256-GCM, hardware Keystore) + `SecureSecretsRepository`
  store the TDLib DB key and GitHub token. `AuthTokenSource` exposes the token synchronously for
  `GithubAuthInterceptor`.

### Navigation 3

No `NavController`; the back stack is app state:

- `ui/navigation/NavKeys.kt` — `@Serializable ... : NavKey` destinations with argument properties.
- `ui/navigation/NavigationState.kt` — per-tab `NavBackStack` + active tab; wraps entries with
  `SaveableStateHolder` and `ViewModelStore` decorators (the latter scopes `hiltViewModel`).
- `ui/navigation/Navigator.kt` — sole mutator; encodes "exit through home".
- `ui/BSideLoaderApp.kt` — `entryProvider { }` and transitions (push/pop slide, tab sideways shift,
  linear predictive-back drag), chosen via `Navigator.isTabSwitch` rather than scene metadata.
- `ui/navigation/ListDetailScene.kt` — side-by-side list + details when `ListDetailWidths` fits
  both beside the rail (details >= 400 dp; list 200..360 dp; single pane below). `AppsListScreen`
  switches to card grid and hides the layout toggle under 320 dp.

Screens take lambdas, never `Navigator`. Nav-argument ViewModels use assisted injection:
`@HiltViewModel(assistedFactory = ...)` + `hiltViewModel<VM, VM.Factory>(creationCallback = ...)`
(see `AppDetailsViewModel`).

### R8 / keep rules

AGP 9 auto-loads `app/src/main/keepRules/*.keep` (`keepRules.includeDefault` adds
`proguard-android-optimize.txt`). `:tdlib` ships `consumer-rules.keep` for JNI and is not minified
separately. `android.r8.strictFullModeForKeepRules` is on: `-keep class A` does not imply keeping
`A`'s default constructor. Verify with `./gradlew :app:assembleRelease` and inspect
`app/build/outputs/mapping/release/configuration.txt` and `mapping.txt`.

### Hidden-API refinement (`dev.rikka.tools.refine`)

`PrivilegedApkInstaller` uses `hidden-stub` classes (`PackageInstallerHidden`) rewritten by refine.
Do **not** apply `alias(libs.plugins.refine)` to `:app`: its `InstrumentationScope.ALL` transform
re-serialises test dependency jars and breaks Robolectric's signed BouncyCastle/Conscrypt jars
("SHA-256 digest error"). `app/build.gradle.kts` registers `RefineFactory` manually in
`androidComponents` (`ALL` for app/androidTest, `PROJECT` for unit tests).

### `:tdlib` module

Prebuilt TDLib libs (from Telegram X) live in `tdlib/src/main/libs/<abi>/` (`libtdjni.so`,
`libsslx.so`, `libcryptox.so`). `TdlibClient` adapts `org.drinkless.tdlib.Client` / `TdApi` to
coroutines; `TelegramRepositoryImpl` maps to domain models. CMake `native-lib` holds only the
obfuscated API secrets.

## Testing

`./gradlew :app:testDebugUnitTest` runs all automated tests (496, JVM-only, no device):

- **Plain JUnit** for pure logic: selection, mappers, errors, use cases, ViewModels, navigation.
- **Robolectric** (`@RunWith(AndroidJUnit4::class)`) for framework code: Room + migrations,
  DataStore, Keystore secrets, WorkManager, notifications, `PackageManager`/`PackageInstaller`,
  receivers, OEM restrictions, and every Compose screen.

There are no instrumented tests (`src/androidTest` only keeps `HiltTestRunner`). Fakes (not mocks)
live in `app/src/test/java/.../testing/`. See `docs/testing.md` for the suite map and Robolectric
quirks (`robolectric.properties` plain `Application`, `@HiltAndroidTest` for `@AndroidEntryPoint`
receivers, scrolling `LazyColumn` screens with `performScrollToNode`, `@Config(sdk = [...])`,
`FakeAndroidKeyStore`, `ShadowCommitOnlySession`, and Windows APK file locks).

## Conventions

- Kotlin official style (`kotlin.code.style=official`), non-transitive R classes, Gradle
  configuration cache on.
- New DI bindings go in `data/di/*Module.kt`; debug-only bindings in `app/src/debug/.../di/`.
- ViewModels are constructor-injected `@HiltViewModel`; screens have a stateless overload taking a
  UI state and callbacks, so they can be tested and previewed without a ViewModel.
- Room schema is exported to `app/schemas`. Changing it means bumping `AppsDatabase.DB_VERSION`,
  adding a `Migration` to `AppsDatabase.MIGRATIONS`, committing the new JSON, and adding a case
  to `AppsDatabaseMigrationTest` (it builds the old database from the committed JSON). There is
  **no** destructive fallback.
- **Kotlin block comments nest.** A `/*` sequence inside a KDoc (for example writing a glob such as
  `src/main/` followed by a double star) silently swallows the rest of the file. Avoid it.

## Adding a source

1. Add a variant to `AppSource` (and `AppSourceKind.storedValue`) in `domain/model/TrackedApp.kt`.
2. Add a repository interface in `domain/repository/SourceRepositories.kt` and its selector in
   `domain/selection/`.
3. Implement the repository in `data/`, with DTOs and a mapper; bind it in `RepositoryModule`.
4. Add branches in `ResolveUpdateUseCase` / `ListUpdateCandidatesUseCase` and in the Room mapper.
5. Add a `SearchSource` entry with its branch in `SearchScreen`, plus a `NavKey` and an
   `AppDetailsArgs` variant.

Nothing else in the UI has to change.
