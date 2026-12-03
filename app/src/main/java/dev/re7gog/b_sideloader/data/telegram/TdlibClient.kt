package dev.re7gog.b_sideloader.data.telegram

import dev.re7gog.b_sideloader.BuildConfig
import dev.re7gog.b_sideloader.core.coroutines.ApplicationScope
import dev.re7gog.b_sideloader.core.coroutines.runCatchingCancellable
import dev.re7gog.b_sideloader.core.log.Logger
import dev.re7gog.b_sideloader.domain.error.AppError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import org.drinkless.tdlib.Client
import org.drinkless.tdlib.TdApi
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume

/**
 * Coroutine-shaped wrapper around TDLib's callback API.
 *
 * TDLib is a single native client that answers every request on its own thread. This class owns
 * that client and turns its two shapes — request/response and a firehose of updates — into
 * `suspend` functions and `Flow`s. It knows nothing about apps or APKs; [TelegramRepositoryImpl]
 * builds domain meaning on top.
 *
 * Errors: [request] throws [AppError.Telegram] instead of returning a `TdApi.Error` object, so a
 * caller cannot forget to check and silently treat an error as "no results".
 */
@Singleton
class TdlibClient @Inject constructor(
    private val parameters: TdApi.SetTdlibParameters,
    @ApplicationScope private val scope: CoroutineScope,
    private val logger: Logger,
) {
    private val _authorizationState = MutableStateFlow<TdApi.AuthorizationState?>(null)
    val authorizationState: StateFlow<TdApi.AuthorizationState?> = _authorizationState.asStateFlow()
    private val _startupError = MutableStateFlow<String?>(null)
    val startupError: StateFlow<String?> = _startupError.asStateFlow()

    /** Chats seen via `UpdateNewChat`, used to resolve ids returned by server-side search. */
    private val _chats = MutableStateFlow<Map<Long, TdApi.Chat>>(emptyMap())

    private val _fileUpdates = MutableSharedFlow<TdApi.File>(extraBufferCapacity = FILE_BUFFER)
    val fileUpdates: SharedFlow<TdApi.File> = _fileUpdates.asSharedFlow()

    private val _authErrors = MutableSharedFlow<String>(extraBufferCapacity = 1)
    val authErrors: SharedFlow<String> = _authErrors.asSharedFlow()

    private val nativeInitialised = AtomicBoolean(false)
    private val clientLock = Any()

    @Volatile
    private var activeClient: Client? = null
    private val generation = AtomicInteger(0)

    /**
     * True until the first non-initialising auth state is observed in this process. If TDLib
     * restores an unfinished login (e.g. `WaitCode`) from disk on startup, we wipe it once so the
     * user is not stranded on "Enter the code" after restarting the app.
     */
    private val checkStartupAuth = AtomicBoolean(true)

    /** Forces creation of the native client. Called once at startup. */
    fun start() {
        runCatchingCancellable { ensureClient() }
            .onFailure { _startupError.value = "TDLib startup failed: ${it.javaClass.simpleName}: ${it.message}" }
            .getOrThrow()
    }

    /**
     * Discards an in-progress login (code/password/email entry) without touching an already
     * signed-in (`Ready`) session. Safe to call from `ViewModel.onCleared()`.
     */
    fun resetPendingAuth() {
        val current = _authorizationState.value ?: return
        if (!current.isPendingLogin()) return
        val client = synchronized(clientLock) { activeClient } ?: return
        checkStartupAuth.set(false)
        _authorizationState.value = null
        logger.i(TAG) { "Resetting unfinished Telegram login" }
        client.send(TdApi.Destroy()) { result ->
            if (result is TdApi.Error) {
                logger.w(TAG) { "Destroy failed: ${result.message}" }
            }
        }
    }

    private fun ensureClient(): Client =
        activeClient ?: synchronized(clientLock) { activeClient ?: createClientLocked() }

    private fun createClientLocked(): Client {
        if (nativeInitialised.compareAndSet(false, true)) {
            System.loadLibrary(NATIVE_LIBRARY)
            if (!BuildConfig.DEBUG) silenceNativeLog()
        }
        val gen = generation.incrementAndGet()
        return Client.create(
            { update -> onUpdate(gen, update) },
            { error ->
                _startupError.value = "TDLib update failed: ${error.javaClass.simpleName}: ${error.message}"
                logger.e(TAG, error) { "TDLib update handler failed" }
            },
            { error ->
                _startupError.value = "TDLib handler failed: ${error.javaClass.simpleName}: ${error.message}"
                logger.e(TAG, error) { "TDLib default handler failed" }
            },
        ).also { activeClient = it }
    }

    /**
     * TDLib's native logger writes to logcat by default, and at its default verbosity that
     * includes the content of messages and updates. Release builds must not leak that.
     *
     * Installing a log message handler replaces the logcat sink entirely; the verbosity is
     * lowered as well so TDLib does not even format the lines. Only fatal messages (which
     * precede a native abort) are passed on, through [Logger].
     */
    private fun silenceNativeLog() {
        Client.setLogMessageHandler(FATAL_LOG_LEVEL) { _, message ->
            logger.e(TAG) { "TDLib fatal: $message" }
        }
        runCatchingCancellable {
            Client.execute(TdApi.SetLogVerbosityLevel(FATAL_LOG_LEVEL))
        }
    }

    private fun onUpdate(gen: Int, update: TdApi.Object) {
        if (gen != generation.get()) return
        when (update) {
            is TdApi.UpdateAuthorizationState -> handleAuthorizationState(gen, update.authorizationState)

            is TdApi.UpdateNewChat -> _chats.update { it + (update.chat.id to update.chat) }

            is TdApi.UpdateChatPosition -> updateChatPosition(update)

            is TdApi.UpdateFile -> _fileUpdates.tryEmit(update.file)

            else -> Unit
        }
    }

    private fun handleAuthorizationState(gen: Int, state: TdApi.AuthorizationState) {
        when {
            state is TdApi.AuthorizationStateWaitTdlibParameters -> {
                _authorizationState.value = state
                // The only request TDLib accepts in this state; everything else is queued
                // by TDLib until it has been answered.
                val client = synchronized(clientLock) { activeClient.takeIf { generation.get() == gen } } ?: return
                client.send(parameters) { result ->
                    if (result is TdApi.Error) {
                        _startupError.value = "TDLib initialization failed (${result.code}): ${result.message}"
                    }
                }
            }

            state is TdApi.AuthorizationStateClosed -> {
                _authorizationState.value = state
                _chats.value = emptyMap()
                synchronized(clientLock) {
                    if (generation.get() == gen) activeClient = null
                }
                scope.launch {
                    synchronized(clientLock) {
                        if (activeClient == null && generation.get() == gen) {
                            runCatchingCancellable { createClientLocked() }.onFailure {
                                _startupError.value = "TDLib restart failed: ${it.javaClass.simpleName}: ${it.message}"
                                logger.e(TAG, it) { "TDLib restart failed" }
                            }
                        }
                    }
                }
            }

            state.isPendingLogin() && checkStartupAuth.compareAndSet(true, false) -> {
                _authorizationState.value = null
                logger.i(TAG) { "Resetting unfinished Telegram login from previous session" }
                val client = synchronized(clientLock) { activeClient.takeIf { generation.get() == gen } } ?: return
                client.send(TdApi.Destroy()) { result ->
                    if (result is TdApi.Error) {
                        logger.w(TAG) { "Destroy on startup failed: ${result.message}" }
                    }
                }
            }

            else -> {
                if (state is TdApi.AuthorizationStateReady || state is TdApi.AuthorizationStateWaitPhoneNumber) {
                    checkStartupAuth.set(false)
                }
                _authorizationState.value = state
            }
        }
    }

    /**
     * Replaces the chat's main-list position.
     *
     * `TdApi.Chat` is mutable and shared with TDLib, so the positions array is copied rather than
     * edited in place — mutating it directly races with the native thread that may be reading it.
     */
    private fun updateChatPosition(update: TdApi.UpdateChatPosition) {
        _chats.update { chats ->
            val chat = chats[update.chatId] ?: return@update chats
            val existing: Array<TdApi.ChatPosition> = chat.positions ?: emptyArray()
            val index = existing.indexOfFirst { it.list is TdApi.ChatListMain }
            chat.positions = if (index >= 0) {
                existing.copyOf().also { it[index] = update.position }
            } else {
                existing + update.position
            }
            chats + (update.chatId to chat)
        }
    }

    /** The chat cache, for resolving ids that a search returned. */
    fun cachedChat(chatId: Long): TdApi.Chat? = _chats.value[chatId]

    /** Sends a request and ignores the answer. For fire-and-forget calls like `SetTdlibParameters`. */
    fun fireAndForget(query: TdApi.Function<out TdApi.Object>) {
        ensureClient().send(query) { result ->
            if (result is TdApi.Error) {
                logger.w(TAG) { "${query::class.java.simpleName} failed: ${result.message}" }
            }
        }
    }

    /**
     * Sends a request and suspends until TDLib answers.
     *
     * @throws AppError.Telegram when TDLib returns an error.
     */
    suspend fun request(query: TdApi.Function<out TdApi.Object>): TdApi.Object {
        val result: TdApi.Object = suspendCancellableCoroutine { continuation ->
            ensureClient().send(query) { answer ->
                if (continuation.isActive) continuation.resume(answer)
            }
        }
        if (result is TdApi.Error) throw AppError.Telegram(result.code, result.message)
        return result
    }

    /**
     * Like [request] but returns `null` on error and for an unexpected response type, for the
     * "absence is a normal answer" cases (an unknown chat, a chat without topics).
     */
    suspend inline fun <reified T : TdApi.Object> requestOrNull(
        query: TdApi.Function<out TdApi.Object>,
    ): T? = try {
        request(query) as? T
    } catch (_: AppError.Telegram) {
        null
    }

    /**
     * Reports auth failures (wrong code, wrong password) to the login screen. These are not
     * exceptions — the user simply has to try again — so they travel as a separate stream.
     */
    fun sendAuthRequest(query: TdApi.Function<out TdApi.Object>) {
        ensureClient().send(query) { result ->
            if (result is TdApi.Error) {
                logger.w(TAG) { "Auth step failed: ${result.message}" }
                _authErrors.tryEmit(result.message)
            }
        }
    }

    private companion object {
        const val TAG = "TDLib"
        const val NATIVE_LIBRARY = "tdjni"
        const val FILE_BUFFER = 100
        const val FATAL_LOG_LEVEL = 0
    }
}

internal fun TdApi.AuthorizationState.isPendingLogin(): Boolean = when (this) {
    is TdApi.AuthorizationStateWaitCode,
    is TdApi.AuthorizationStateWaitPassword,
    is TdApi.AuthorizationStateWaitEmailAddress,
    is TdApi.AuthorizationStateWaitEmailCode,
    is TdApi.AuthorizationStateWaitRegistration,
    is TdApi.AuthorizationStateWaitOtherDeviceConfirmation,
    -> true

    else -> false
}
