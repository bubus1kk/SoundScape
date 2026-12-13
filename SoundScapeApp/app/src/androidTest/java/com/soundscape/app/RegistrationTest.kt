package com.soundscape.app

import android.graphics.Bitmap
import android.os.Bundle
import android.os.Parcel
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.ui.Modifier
import android.view.WindowInsets
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import android.util.Base64
import androidx.activity.ComponentActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.unit.Density
import androidx.test.platform.app.InstrumentationRegistry
import com.soundscape.app.core.data.EncryptedSessionStore
import com.soundscape.app.core.data.NetworkErrorMapper
import com.soundscape.app.core.data.RemoteAccountRepository
import com.soundscape.app.core.data.RemoteCall
import com.soundscape.app.core.data.SessionAuthorization
import com.soundscape.app.core.data.SessionState
import com.soundscape.app.core.data.SupabaseProfileSession
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeMode
import com.soundscape.app.core.designsystem.ui.theme.SoundScapeTheme
import com.soundscape.app.core.designsystem.ui.theme.ThemeOptions
import com.soundscape.app.core.domain.model.AccountSession
import com.soundscape.app.core.network.AccessTokenProvider
import com.soundscape.app.core.network.ConnectivityChecker
import com.soundscape.app.core.network.NetworkConfig
import com.soundscape.app.core.network.NetworkModule
import com.soundscape.app.core.network.SessionApi
import com.soundscape.app.presentation.profile.PendingConfirmation
import com.soundscape.app.presentation.profile.RegistrationPhase
import com.soundscape.app.presentation.profile.RegistrationScreen
import com.soundscape.app.presentation.profile.RegistrationViewModel
import dagger.Lazy
import java.io.File
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.tls.HandshakeCertificates
import okhttp3.tls.HeldCertificate
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNotNull
import org.junit.Rule
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory

class RegistrationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val server = MockWebServer()
    private val args = InstrumentationRegistry.getArguments()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private lateinit var model: RegistrationViewModel
    private lateinit var account: RemoteAccountRepository
    private val accepted = mutableListOf<PendingConfirmation>()
    private var exits = 0

    @After fun close() {
        if (::model.isInitialized) compose.runOnIdle { model.clearForm() }
        if (::model.isInitialized) server.shutdown()
    }

    private fun open(scale: Float = 1f, dark: Boolean = false, bridge: String? = null) {
        val cert = HeldCertificate.Builder().addSubjectAlternativeName("localhost").build()
        server.useHttps(HandshakeCertificates.Builder().heldCertificate(cert).build().sslSocketFactory(), false)
        server.start()
        val trust = if (bridge == null) cert.certificate else CertificateFactory.getInstance("X.509")
            .generateCertificate(Base64.decode(bridge, Base64.DEFAULT).inputStream()) as X509Certificate
        val tls = HandshakeCertificates.Builder().addTrustedCertificate(trust).build()
        val port = if (bridge == null) server.port else 55330
        val config = NetworkConfig("https://localhost:$port/", "sb_publishable_fixture")
        val client = NetworkModule.client(config, AccessTokenProvider { error("Unexpected session") }).newBuilder()
            .sslSocketFactory(tls.sslSocketFactory(), tls.trustManager).build()
        val json = Json { ignoreUnknownKeys = true }
        val api = Lazy {
            Retrofit.Builder().baseUrl(config.url).client(client)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
                .create(SessionApi::class.java)
        }
        val remote = RemoteCall(config, ConnectivityChecker { false }, NetworkErrorMapper(json))
        val state = SessionState(EncryptedSessionStore(context, config))
        val auth = SessionAuthorization(api, remote, state)
        val session = SupabaseProfileSession(api, Lazy { error("Unexpected profile") }, remote, state, auth)
        account = RemoteAccountRepository(api, remote, session, json, auth)
        model = RegistrationViewModel(account)
        compose.setContent {
            val mode = if (dark) SoundScapeMode.Dark else SoundScapeMode.Light
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                SoundScapeTheme(ThemeOptions(mode = mode)) {
                    Box(Modifier.background(SoundScapeTheme.colors.surface).systemBarsPadding()) {
                        RegistrationScreen(model, { exits++ }) { accepted.add(it) }
                    }
                }
            }
        }
    }

    private fun capture(name: String) {
        if (args.getString("ss25") != "1") return
        val file = File(context.getExternalFilesDir("ss25"), "$name.png")
        file.outputStream().use {
            check(compose.onRoot().captureToImage().asAndroidBitmap().compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun submit() = compose.onNodeWithText("Создать аккаунт").performScrollTo().performClick()

    private fun fill(email: String = "demo@example.test") {
        val password = UUID.randomUUID().toString().take(8)
        compose.onNodeWithTag("Email").performTextReplacement(email)
        compose.onNodeWithTag("Password").performTextReplacement(password)
        compose.onNodeWithTag("Repeat").performTextReplacement(password)
    }

    @Test fun validationAndExit() {
        open()
        compose.onNodeWithText("Подтверждение почты").assertDoesNotExist()
        capture("07")
        compose.onNodeWithTag("Email").performTextInput("wrong-address")
        submit()
        val message = compose.onNodeWithText("Введи корректный email")
        compose.waitUntil(5000) { message.isDisplayed() }
        message.assertIsDisplayed()
        capture("08")
        assertEquals(0, server.requestCount)
        compose.onNodeWithContentDescription("Показать пароль").performClick()
        compose.onNodeWithContentDescription("Скрыть пароль").performClick()
        compose.onNodeWithText("Войти").performScrollTo().performClick()
        assertEquals(1, exits)
        assertTrue(model.state.value.email.isEmpty())
    }

    @Test fun policyLoadingAndRetry() {
        open()
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error_code":"weak_password"}"""))
        server.enqueue(MockResponse().setResponseCode(503).setHeadersDelay(2, TimeUnit.SECONDS))
        fill()
        submit()
        compose.waitUntil(5000) { model.state.value.phase == RegistrationPhase.Invalid }
        capture("09")
        compose.onNodeWithText("Создать аккаунт").performScrollTo().performTouchInput { doubleClick() }
        compose.onNodeWithText("Создаём аккаунт…").performScrollTo().assertIsNotEnabled()
        capture("10")
        compose.waitUntil(7000) { model.state.value.phase == RegistrationPhase.Failed }
        capture("11")
        assertEquals(2, server.requestCount)
        compose.runOnIdle { compose.activity.onBackPressedDispatcher.onBackPressed() }
        assertEquals(1, exits)
    }

    @Test fun keyboardAndScale() {
        open(scale = 1.4f, dark = true)
        val email = compose.onNodeWithTag("Email")
        email.performScrollTo().performClick().performTextInput("very.long.address.for.registration.qa@example.test")
        capture("long")
        compose.onNodeWithTag("Password").performScrollTo().performClick()
        compose.onNodeWithText("Создать аккаунт").performScrollTo().assertIsDisplayed()
        capture("keyboard")
        if (args.getString("ss25") == "1") {
            val window = compose.activity.window
            compose.runOnIdle { window.insetsController?.show(WindowInsets.Type.ime()) }
            compose.waitUntil(5000) { window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.ime()) }
            compose.waitForIdle()
            val image = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(context.getExternalFilesDir("ss25"), "ime.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
    }

    @Test fun connectionFailureShowsNeutralError() {
        open()
        server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AT_START))
        fill()
        submit()
        compose.waitUntil(8000) { model.state.value.phase == RegistrationPhase.NetworkError }
        compose.onNodeWithText("Не удалось создать аккаунт").assertIsDisplayed()
        capture("network")
    }

    @Test fun passwordsAreAbsentFromSavedState() {
        open()
        val secret = UUID.randomUUID().toString()
        compose.onNodeWithTag("Password").performTextReplacement(secret)
        compose.onNodeWithTag("Repeat").performTextReplacement(secret)
        compose.runOnIdle {
            val state = Bundle()
            InstrumentationRegistry.getInstrumentation().callActivityOnSaveInstanceState(compose.activity, state)
            val parcel = Parcel.obtain()
            try {
                parcel.writeBundle(state)
                val bytes = parcel.marshall()
                check(!bytes.toString(Charsets.UTF_16LE).contains(secret))
                check(!bytes.toString(Charsets.UTF_8).contains(secret))
            } finally {
                parcel.recycle()
            }
        }
    }

    @Test fun neutralFailures() {
        open()
        fill()
        server.enqueue(MockResponse().setResponseCode(422).setBody("""{"error_code":"user_already_exists"}"""))
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "30"))
        submit()
        compose.waitUntil(5000) { model.state.value.phase == RegistrationPhase.Failed }
        capture("duplicate")
        submit()
        compose.waitUntil(5000) { model.state.value.phase == RegistrationPhase.RateLimited }
        compose.onNodeWithText("Создать аккаунт").assertIsNotEnabled()
        capture("limited")
    }

    @Test fun localSignup() {
        val bridge = args.getString("ss25LocalCertificate")
        assumeNotNull(bridge)
        open(bridge = bridge)
        val email = "android-${UUID.randomUUID()}@example.test"
        fill(email)
        submit()
        compose.waitUntil(10000) { accepted.isNotEmpty() }
        assertEquals(email, accepted.single().email)
        assertEquals("profile/confirm-email", accepted.single().route)
        assertEquals(AccountSession.Guest, account.session.value)
        assertTrue(model.state.value.password.isEmpty() && model.state.value.repeat.isEmpty())
    }
}
