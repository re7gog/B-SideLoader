package dev.re7gog.b_sideloader.data.installer

import android.app.Application
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.re7gog.b_sideloader.core.log.NoopLogger
import dev.re7gog.b_sideloader.data.device.AppVisibility
import dev.re7gog.b_sideloader.data.installer.privileged.PrivilegedApkInstallerFactory
import dev.re7gog.b_sideloader.data.installer.session.SessionApkInstaller
import dev.re7gog.b_sideloader.data.installer.session.SessionPreapprover
import dev.re7gog.b_sideloader.data.installer.session.UpdateFactsReader
import dev.re7gog.b_sideloader.domain.model.DownloadProgress
import dev.re7gog.b_sideloader.domain.model.DownloadRef
import dev.re7gog.b_sideloader.testing.FakeSettingsRepository
import dev.re7gog.b_sideloader.testing.FakeTelegramRepository
import dev.re7gog.b_sideloader.testing.TestDispatcherProvider
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class InstallerGatewayTelegramDownloadTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `downloading from telegram discards any stale local copy before starting download`() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        val application: Application = ApplicationProvider.getApplicationContext()
        val tempFile = tempFolder.newFile("42.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val telegram = FakeTelegramRepository().apply {
            downloadedFilePath = { tempFile.absolutePath }
        }
        val bus = InstallEventBus()
        val sessionInstaller = SessionApkInstaller(
            context = application,
            bus = bus,
            visibility = AppVisibility(application),
            logger = NoopLogger,
        )
        val factsReader = UpdateFactsReader(application)
        val gateway = InstallerGatewayImpl(
            settingsRepository = FakeSettingsRepository(),
            sessionInstaller = sessionInstaller,
            preapprover = SessionPreapprover(application, sessionInstaller, factsReader, NoopLogger),
            updateFacts = factsReader,
            privilegedFactory = PrivilegedApkInstallerFactory(application, NoopLogger),
            httpApkSource = HttpApkSource(application, OkHttpClient()),
            telegramRepository = telegram,
            dispatchers = TestDispatcherProvider(dispatcher),
            logger = NoopLogger,
        )

        val events = gateway.download(DownloadRef.TelegramFile(fileId = 42, sizeBytes = 3L)).toList()

        assertEquals(listOf("discard:42", "download:42"), telegram.fileOperations)
        assertTrue(events.last() is DownloadProgress.Downloaded)
    }
}
