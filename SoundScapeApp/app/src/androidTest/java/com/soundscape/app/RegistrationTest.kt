package com.soundscape.app

import android.graphics.Bitmap
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContextWrapper
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.performSemanticsAction
import com.soundscape.app.core.domain.model.EmailVerificationProof
import com.soundscape.app.core.domain.model.EmailVerificationPurpose
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.soundscape.app.navigation.ProfileNavigation
import com.soundscape.app.navigation.installAccountRoutes
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.performTextClearance
import androidx.compose.ui.test.assertIsFocused
import com.soundscape.app.core.domain.model.DomainResult
import com.soundscape.app.core.network.ProfileApi
import com.soundscape.app.presentation.profile.ConfirmationPhase
import com.soundscape.app.presentation.profile.EmailConfirmationScreen
import com.soundscape.app.presentation.profile.ProfileSignInScreen
import com.soundscape.app.presentation.profile.SignInActions
import com.soundscape.app.presentation.profile.SignInPhase
import com.soundscape.app.presentation.profile.SignInState
import com.soundscape.app.presentation.profile.SignInViewModel
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeFalse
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
import androidx.compose.ui.test.assertIsEnabled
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
import com.soundscape.app.core.data.SupabasePasswordRecovery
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
import com.soundscape.app.presentation.profile.RecoveryViewModel
import com.soundscape.app.presentation.profile.RecoveryOperation
import com.soundscape.app.presentation.profile.RecoveryNotice
import dagger.Lazy
import java.io.File
import java.nio.file.Files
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
    private lateinit var signInModel: SignInViewModel
    private lateinit var recoveryModel: RecoveryViewModel
    private lateinit var account: RemoteAccountRepository
    private val accepted = mutableListOf<PendingConfirmation>()
    private lateinit var mailbox: OkHttpClient
    private lateinit var reopen: () -> RemoteAccountRepository
    private var recoveryStorage: File? = null
    private val stage = mutableStateOf("register")
    private var exits = 0
    private var signInOpened = false

    @After fun close() {
        if (::model.isInitialized) compose.runOnIdle {
            model.confirmation.clear()
            model.clearForm()
            signInModel.confirmation.clear()
            signInModel.clear()
            recoveryModel.cancel()
        }
        if (::model.isInitialized) server.shutdown()
        recoveryStorage?.deleteRecursively()
    }

    private fun open(scale: Float = 1f, dark: Boolean = false, bridge: String? = null, isolateSession: Boolean = false) {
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
        mailbox = OkHttpClient.Builder().sslSocketFactory(tls.sslSocketFactory(), tls.trustManager).build()
        val profiles = Lazy {
            Retrofit.Builder().baseUrl(config.url).client(client)
                .addConverterFactory(json.asConverterFactory("application/json".toMediaType())).build()
                .create(ProfileApi::class.java)
        }
        fun repository(state: SessionState): RemoteAccountRepository {
            val auth = SessionAuthorization(api, remote, state)
            val session = SupabaseProfileSession(api, profiles, remote, state, auth)
            return RemoteAccountRepository(api, remote, session, json, auth)
        }
        val storageContext = if (isolateSession) {
            val directory = Files.createTempDirectory(context.cacheDir.toPath(), "ss27-session").toFile()
            recoveryStorage = directory
            object : ContextWrapper(context) {
                override fun getNoBackupFilesDir(): File = directory
            }
        } else context
        val state = SessionState(EncryptedSessionStore(storageContext, config))
        reopen = { repository(SessionState(EncryptedSessionStore(storageContext, config))) }
        account = repository(state)
        recoveryModel = RecoveryViewModel(SupabasePasswordRecovery(api, remote, state))
        model = RegistrationViewModel(account)
        signInModel = SignInViewModel(account)
        compose.setContent {
            val mode = if (dark) SoundScapeMode.Dark else SoundScapeMode.Light
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, scale)) {
                SoundScapeTheme(ThemeOptions(mode = mode)) {
                    Box(Modifier.background(SoundScapeTheme.colors.surface).systemBarsPadding()) {
                        when (stage.value) {
                            "login" -> LocalRegistrationGraph()
                            "confirm" -> EmailConfirmationScreen(model.confirmation) { stage.value = it.name }
                            "register" -> RegistrationScreen(model, { exits++ }) { accepted.add(it) }
                        }
                    }
                }
            }
        }
    }

    private fun capture(name: String, fullWindow: Boolean = false) {
        if (args.getString("ss25") != "1") return
        val directory = if (name.startsWith("ss27-")) {
            File(context.filesDir, "ss27-evidence").apply { mkdirs() }
        } else context.getExternalFilesDir("ss25")
        val file = File(directory, "$name.png")
        val image = if (fullWindow) InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        else compose.onRoot().captureToImage().asAndroidBitmap()
        file.outputStream().use {
            check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
        }
    }

    private fun submit() = compose.onNodeWithText("Создать аккаунт").performScrollTo().performClick()

    private fun fill(email: String = "demo@example.test", password: String = UUID.randomUUID().toString().take(8)) {
        compose.onNodeWithTag("Email").performTextReplacement(email)
        compose.onNodeWithTag("Password").performTextReplacement(password)
        compose.onNodeWithTag("Repeat").performTextReplacement(password)
    }

    @Test fun validationAndExit() {
        open()
        compose.onNodeWithText("Подтверждение почты").assertDoesNotExist()
        capture("07")
        compose.awaitActivityFocus()
        compose.onNodeWithTag("Email").performTextReplacement("wrong-address")
        compose.runOnIdle { assertEquals("wrong-address", model.state.value.email) }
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

    @Test fun confirmationStates() {
        openConfirmation("demo@example.test")
        capture("ss26-main")
        val field = compose.onNodeWithTag("Otp")
        field.performClick().performTextInput("001")
        capture("ss26-partial")
        if (args.getString("ss25") == "1") {
            val image = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
            File(context.getExternalFilesDir("ss25"), "ss26-keyboard.png").outputStream().use {
                check(image.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        }
        val confirm = compose.onNodeWithText("Подтвердить")
        confirm.assertIsNotEnabled()
        field.performTextClearance()
        compose.waitUntil(5_000) { model.confirmation.state.value.code.isEmpty() }
        compose.awaitActivityFocus()
        field.assertIsFocused()
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        compose.runOnIdle { clipboard.setPrimaryClip(ClipData.newPlainText("fixture", "023456")) }
        compose.waitUntil(5_000) {
            compose.runOnUiThread {
                compose.activity.hasWindowFocus() &&
                    clipboard.primaryClip?.getItemAt(0)?.text?.toString() == "023456"
            }
        }
        field.performSemanticsAction(SemanticsActions.PasteText)
        compose.waitUntil(5_000) { model.confirmation.state.value.code.length == 6 }
        assertTrue(model.confirmation.state.value.code == "023456")
        capture("ss26-ready")
        assertEquals(0, server.requestCount)
        server.enqueue(MockResponse().setResponseCode(403).setBody("""{"error_code":"otp_expired"}""")
            .setBodyDelay(2, TimeUnit.SECONDS))
        confirm.performScrollTo().performClick()
        capture("ss26-checking")
        compose.waitUntil(10000) { model.confirmation.state.value.phase == ConfirmationPhase.Invalid }
        capture("ss26-invalid")
        server.shutdown()
        confirm.performScrollTo().performClick()
        compose.waitUntil(10000) { model.confirmation.state.value.phase == ConfirmationPhase.Offline }
        capture("ss26-offline")
    }

    private fun openConfirmation(email: String, dark: Boolean = false, scale: Float = 1f, age: Long = 0) {
        open(scale, dark)
        compose.runOnIdle {
            model.confirmation.begin(PendingConfirmation(email, android.os.SystemClock.elapsedRealtime() - age))
            stage.value = "confirm"
        }
        compose.waitForIdle()
    }

    @Test fun confirmationResend() {
        openConfirmation("demo@example.test", age = 61000)
        capture("ss26-resend")
        server.enqueue(MockResponse().setBody("{}"))
        compose.onNodeWithText("Отправить код повторно").performScrollTo().performClick()
        compose.waitUntil(10000) { model.confirmation.state.value.phase == ConfirmationPhase.Sent }
        capture("ss26-sent")
        compose.onNodeWithText("Изменить почту").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("Edit", stage.value) }
    }

    @Test fun confirmationDark() {
        openConfirmation("demo@example.test", dark = true)
        capture("ss26-dark")
    }

    @Test fun confirmationLarge() {
        openConfirmation("long-address-for-layout-tests-123456789@subdomain.example.test", scale = 1.5f)
        capture("ss26-large")
    }

    @Composable
    private fun LocalRegistrationGraph() {
        val controller = rememberNavController()
        NavHost(controller, startDestination = "goal") {
            composable("goal") {
                LaunchedEffect(Unit) {
                    if (account.session.value is AccountSession.Active) {
                        check(controller.previousBackStackEntry == null)
                        stage.value = "done"
                    } else if (!signInOpened) {
                        signInOpened = true
                        controller.navigate(ProfileNavigation.SignIn)
                    } else {
                        stage.value = "guest"
                    }
                }
            }
            installAccountRoutes(
                controller, signIn = { signInModel },
                registration = { model },
                recovery = { recoveryModel },
            )
        }
    }

    @Test fun localConfirmation() {
        val bridge = args.getString("ss25LocalCertificate")
        assumeNotNull(bridge)
        assumeFalse(File(context.noBackupFilesDir, "soundscape-session").exists())
        stage.value = "login"
        open(bridge = bridge)
        compose.onNodeWithText("Зарегистрироваться").performScrollTo().performClick()
        val email = "android-${UUID.randomUUID()}@example.test"
        val password = UUID.randomUUID().toString()
        fill(email, password)
        submit()
        compose.waitUntil(15000) { model.confirmation.state.value.email == email }
        compose.waitForIdle()
        assertEquals(AccountSession.Guest, account.session.value)
        assertEquals(email, model.confirmation.state.value.email)
        val code = delivery(email)
        val otp = compose.onNodeWithTag("Otp")
        otp.performTextInput(if (code == "000000") "111111" else "000000")
        val confirm = compose.onNodeWithText("Подтвердить")
        confirm.performScrollTo().performClick()
        compose.waitUntil(10000) { model.confirmation.state.value.phase == ConfirmationPhase.Invalid }
        otp.performTextClearance()
        otp.performTextInput(code)
        confirm.performScrollTo().performClick()
        compose.waitUntil(15000) { stage.value == "done" }
        assertTrue(model.confirmation.state.value.code.isEmpty())
        assertTrue(model.confirmation.state.value.email.isEmpty())
        if (args.getString("ss26Restart") == "prepare") return
        runBlocking {
            val owner = (account.session.value as AccountSession.Active).userId
            val restored = reopen()
            assertTrue((restored.currentUser() as? DomainResult.Success)?.value?.id == owner)
            restored.logout()
            assertTrue(restored.session.value == AccountSession.Guest)
            assertTrue((restored.signIn(email, password) as? DomainResult.Success)?.value?.id == owner)
            restored.logout()
            assertTrue(restored.session.value == AccountSession.Guest)
        }
    }

    private fun delivery(email: String, purpose: String = "signup"): String {
        val request = Request.Builder().url("https://localhost:55330/test-mail/$email?purpose=$purpose").build()
        return mailbox.newCall(request).execute().use {
            check(it.isSuccessful)
            it.body!!.string()
        }
    }

    @Test fun localPasswordSignInAfterWrongPassword() {
        val bridge = args.getString("ss25LocalCertificate")
        assumeNotNull(bridge)
        assumeFalse(File(context.noBackupFilesDir, "soundscape-session").exists())
        stage.value = "login"
        open(bridge = bridge)
        val email = "android-${UUID.randomUUID()}@example.test"
        val password = UUID.randomUUID().toString()
        val enrolled = runBlocking {
            assertTrue(account.register(email, password) is DomainResult.Success)
            val proof = EmailVerificationProof.Code(email, delivery(email))
            assertTrue(account.verifyEmail(EmailVerificationPurpose.SIGN_UP, proof) is DomainResult.Success)
            val id = (account.session.value as AccountSession.Active).userId
            account.logout()
            id
        }
        enterSignIn(email, "wrong")
        compose.waitUntil(15000) { displays("Проверь email и пароль.") }
        capture("ss24-invalid-credentials-local")
        assertEquals(AccountSession.Guest, account.session.value)
        enterSignIn(email, password)
        compose.waitUntil(15000) { stage.value == "done" }
        assertEquals(enrolled, (account.session.value as AccountSession.Active).userId)
        if (args.getString("ss26Restart") == "prepare") return
        runBlocking {
            val restored = reopen()
            assertEquals(enrolled, (restored.currentUser() as DomainResult.Success).value?.id)
            restored.logout()
            assertEquals(AccountSession.Guest, restored.session.value)
        }
    }

    @Test fun localUnconfirmedPasswordSignInReturnsThroughConfirmation() {
        val bridge = args.getString("ss25LocalCertificate")
        assumeNotNull(bridge)
        assumeFalse(File(context.noBackupFilesDir, "soundscape-session").exists())
        stage.value = "login"
        open(bridge = bridge)
        val email = "android-${UUID.randomUUID()}@example.test"
        val password = UUID.randomUUID().toString()
        runBlocking { assertTrue(account.register(email, password) is DomainResult.Success) }
        val originalCode = delivery(email)
        enterSignIn(email, password)
        compose.waitUntil(15000) { displays("Перейти к подтверждению") }
        capture("ss24-email-not-confirmed-local")
        assertEquals(AccountSession.Guest, account.session.value)
        compose.onNodeWithText("Перейти к подтверждению").performScrollTo().performClick()
        compose.waitUntil(15000) { signInModel.confirmation.state.value.email == email }
        val otp = compose.onNodeWithTag("Otp")
        otp.performScrollTo().assertIsDisplayed()
        assertTrue(delivery(email) == originalCode)
        otp.performClick().performTextReplacement(originalCode)
        compose.waitUntil(10000) { signInModel.confirmation.state.value.ready }
        compose.onNodeWithText("Подтвердить").performScrollTo().assertIsEnabled()
            .performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(15000) { stage.value == "done" }
        assertTrue(account.session.value is AccountSession.Active)
        runBlocking { account.logout() }
    }

    @Test fun passwordFormValidationRecoveryRegistrationAndGuest() {
        stage.value = "login"
        open()
        capture("ss24-main")
        compose.onNodeWithText("Войти").performScrollTo().performClick()
        compose.onNodeWithText("Укажи адрес электронной почты").assertIsDisplayed()
        compose.onNodeWithTag("SignInEmail").performTextReplacement("incorrect-address")
        compose.onNodeWithText("Войти").performScrollTo().performClick()
        compose.onNodeWithText("Введи корректный адрес электронной почты").assertIsDisplayed()
        capture("ss24-invalid-fields")
        compose.onNodeWithTag("SignInPassword").performTextInput(" x ")
        compose.onNodeWithContentDescription("Показать пароль").performClick()
        compose.onNodeWithContentDescription("Скрыть пароль").assertIsDisplayed()
        compose.onNodeWithContentDescription("Скрыть пароль").performClick()
        compose.onNodeWithText("Забыли пароль?").performScrollTo().performClick()
        compose.onNodeWithText("Восстановление пароля").assertIsDisplayed()
        capture("ss27-email")
        compose.onNodeWithText("Отправить код").performScrollTo().performClick()
        compose.onNodeWithText("Введи корректный email").assertIsDisplayed()
        capture("ss27-email-error")
        compose.onNodeWithContentDescription("Назад").performClick()
        assertTrue(signInModel.state.value.password.isEmpty())
        compose.onNodeWithText("Зарегистрироваться").performScrollTo().performClick()
        compose.waitUntil(5000) { displays("Создать аккаунт") }
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Продолжить без аккаунта").performScrollTo().performClick()
        compose.waitUntil(5000) { stage.value == "guest" }
        assertEquals(0, server.requestCount)
        assertEquals(AccountSession.Guest, account.session.value)
    }

    @Test fun passwordScreenStatePreviews() {
        if (args.getString("ss25") != "1") return
        val form = mutableStateOf(SignInState(email = "demo@example.test", password = "synthetic"))
        compose.setContent {
            SoundScapeTheme {
                Box(Modifier.background(SoundScapeTheme.colors.surface).systemBarsPadding()) {
                    ProfileSignInScreen(form.value, snapshotActions())
                }
            }
        }
        val states = mapOf(
            "loading" to SignInPhase.SigningIn,
            "invalid-credentials" to SignInPhase.InvalidCredentials,
            "offline" to SignInPhase.Offline,
            "expired" to SignInPhase.Expired,
            "revoked" to SignInPhase.Revoked,
            "email-not-confirmed" to SignInPhase.EmailNotConfirmed,
        )
        for ((name, phase) in states) {
            compose.runOnIdle { form.value = form.value.copy(phase = phase) }
            capture("ss24-$name")
        }
    }

    @Test fun passwordScreenLongEmailLargeTypeAndKeyboard() {
        stage.value = "login"
        open(scale = 1.5f, dark = true)
        val email = compose.onNodeWithTag("SignInEmail")
        email.performScrollTo().performClick().performTextInput(
            "very.long.address.for.registration.qa@example.test",
        )
        capture("ss24-large-dark")
        if (args.getString("ss25") == "1") {
            val window = compose.activity.window
            compose.runOnIdle { window.insetsController?.show(WindowInsets.Type.ime()) }
            compose.waitUntil(10000) { window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.ime()) }
            val file = File(context.getExternalFilesDir("ss25"), "ss24-keyboard.png")
            val display = checkNotNull(InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot())
            file.outputStream().use { check(display.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        }
        compose.onNodeWithText("Войти").performScrollTo().assertIsDisplayed()
    }

    private fun snapshotActions() = SignInActions({}, {}, {}, {}, {}, {}, {}, {})

    private fun enterSignIn(email: String, password: String) {
        compose.onNodeWithTag("SignInEmail").performTextReplacement(email)
        compose.onNodeWithTag("SignInPassword").performTextReplacement(password)
        compose.onNodeWithText("Войти").performScrollTo().performClick()
    }

    private fun displays(text: String) = compose.onNodeWithText(text).isDisplayed()

    @Test fun localPasswordRecoveryReturnsToSignInAndOnlyTheNewPasswordWorks() {
        val bridge = args.getString("ss25LocalCertificate")
        assumeNotNull(bridge)
        val restartProof = args.getString("ss27Restart") == "prepare"
        if (restartProof) assumeFalse(File(context.noBackupFilesDir, "soundscape-session").exists())
        stage.value = "login"
        open(bridge = bridge, isolateSession = !restartProof)
        val email = "android-${UUID.randomUUID()}@example.test"
        val oldPassword = UUID.randomUUID().toString()
        val newPassword = UUID.randomUUID().toString()
        val owner = runBlocking {
            assertTrue(account.register(email, oldPassword) is DomainResult.Success)
            val proof = EmailVerificationProof.Code(email, delivery(email))
            val verified = account.verifyEmail(EmailVerificationPurpose.SIGN_UP, proof)
            assertTrue(verified is DomainResult.Success)
            val userId = (account.session.value as AccountSession.Active).userId
            account.logout()
            userId
        }

        compose.onNodeWithTag("SignInEmail").performTextReplacement(email)
        compose.onNodeWithText("Забыли пароль?").performScrollTo().performClick()
        compose.waitUntil(5000) { recoveryModel.state.value.email == email }
        capture("ss27-prefill")
        compose.onNodeWithText("Отправить код").performScrollTo().performClick()
        compose.waitUntil(15000) { displays("Проверь почту") }
        capture("ss27-code")
        val code = delivery(email, purpose = "recovery")
        assertTrue(code.matches(Regex("[0-9]{6}")))
        val different = if (code == "000000") "111111" else "000000"
        val otp = compose.onNodeWithTag("Otp")
        otp.performScrollTo().performClick().performTextReplacement(different.take(3))
        capture("ss27-partial-code")
        otp.performTextReplacement(different)
        capture("ss27-full-incorrect-code")
        compose.onNodeWithText("Подтвердить").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(15000) { displays("Код неверен или срок его действия истёк.") }
        capture("ss27-invalid-code")
        otp.performScrollTo().performClick().performTextReplacement(code)
        compose.onNodeWithText("Подтвердить").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(15000) { compose.onNodeWithTag("RecoveryPassword").isDisplayed() }
        capture("ss27-password")
        assertEquals(AccountSession.Guest, account.session.value)
        runBlocking { assertEquals(DomainResult.Success(null), account.currentUser()) }
        assertTrue(recoveryModel.state.value.code.isEmpty())

        compose.onNodeWithTag("RecoveryPassword").performTextReplacement("1234567")
        compose.onNodeWithText("Сохранить пароль").performScrollTo().performClick()
        compose.waitUntil(5000) { recoveryModel.state.value.fieldError?.reason == "too_short" }
        capture("ss27-short-password")
        compose.onNodeWithTag("RecoveryPassword").performTextReplacement(newPassword)
        compose.onNodeWithTag("RecoveryRepeated").performTextReplacement("mismatch")
        compose.onNodeWithText("Сохранить пароль").performScrollTo().performClick()
        compose.waitUntil(5000) { displays("Пароли не совпадают") }
        capture("ss27-mismatch")
        compose.onNodeWithTag("RecoveryRepeated").performTextReplacement(newPassword)
        compose.onNodeWithText("Сохранить пароль").performScrollTo().performClick()
        compose.waitUntil(15000) { displays("Пароль изменён") }
        capture("ss27-success")
        assertEquals(AccountSession.Guest, account.session.value)
        compose.onNodeWithText("Перейти ко входу").performScrollTo().performClick()
        enterSignIn(email, oldPassword)
        compose.waitUntil(15000) { displays("Проверь email и пароль.") }
        enterSignIn(email, newPassword)
        compose.waitUntil(15000) { stage.value == "done" }
        assertEquals(owner, (account.session.value as AccountSession.Active).userId)
        if (restartProof) return
        runBlocking {
            val restored = reopen()
            assertEquals(owner, (restored.currentUser() as DomainResult.Success).value?.id)
            restored.logout()
        }
    }

    @Test fun recoveryKeepsLongEmailAndOtpAccessibleInDarkThemeAtLargeFontScale() {
        stage.value = "login"
        open(scale = 1.5f, dark = true)
        val email = "a".repeat(54) + "@mail.example.test"
        compose.onNodeWithTag("SignInEmail").performTextReplacement(email)
        compose.onNodeWithText("Забыли пароль?").performScrollTo().performClick()
        compose.waitUntil(5000) { recoveryModel.state.value.email == email }
        capture("ss27-large-dark-email")
        server.enqueue(MockResponse().setBody("{}").setHeadersDelay(2, TimeUnit.SECONDS))
        compose.onNodeWithText("Отправить код").performScrollTo().performClick()
        compose.waitUntil(1000) { recoveryModel.state.value.operation == RecoveryOperation.Send }
        capture("ss27-sending")
        compose.waitUntil(10000) { displays("Проверь почту") }
        compose.onNodeWithText("Открыть почту").assertDoesNotExist()
        compose.onNodeWithText("Изменить почту").assertDoesNotExist()
        val otp = compose.onNodeWithTag("Otp")
        otp.performScrollTo().assertIsDisplayed()
        capture("ss27-large-dark-otp")
        otp.performClick().performTextReplacement("023")
        compose.onNodeWithText("Подтвердить").performScrollTo().assertIsNotEnabled()
        capture("ss27-dark-focused-code")
        if (args.getString("ss25") == "1") {
            val window = compose.activity.window
            compose.runOnIdle { window.insetsController?.show(WindowInsets.Type.ime()) }
            compose.waitUntil(5000) { window.decorView.rootWindowInsets.isVisible(WindowInsets.Type.ime()) }
            compose.onNodeWithText("Подтвердить").performScrollTo().assertIsDisplayed()
            capture("ss27-dark-keyboard", fullWindow = true)
            compose.runOnIdle { window.insetsController?.hide(WindowInsets.Type.ime()) }
            compose.waitUntil(65_000) { recoveryModel.state.value.seconds == 0L }
            capture("ss27-resend-available")
        }
        assertEquals(1, server.requestCount)
    }

    @Test fun recoveryOfflineRequestOffersRetryWithoutSendingAgain() {
        stage.value = "login"
        open()
        server.enqueue(MockResponse().setSocketPolicy(okhttp3.mockwebserver.SocketPolicy.DISCONNECT_AT_START))
        compose.onNodeWithTag("SignInEmail").performTextReplacement("offline@example.test")
        compose.onNodeWithText("Забыли пароль?").performScrollTo().performClick()
        compose.waitUntil(5000) { recoveryModel.state.value.email == "offline@example.test" }
        compose.onNodeWithText("Отправить код").performScrollTo().performClick()
        compose.waitUntil(8000) { recoveryModel.state.value.notice == RecoveryNotice.Offline }
        compose.onNodeWithText("Отправить код").assertIsEnabled()
        capture("ss27-offline")
    }

    @Test fun recoverySavingShowsProgressAndClearsPasswords() {
        stage.value = "login"
        open(isolateSession = true)
        val email = "saving@example.test"
        val owner = UUID.randomUUID()
        val password = UUID.randomUUID().toString()
        server.enqueue(MockResponse().setBody("{}"))
        server.enqueue(MockResponse().setBody("""
            {"access_token":"fixture","refresh_token":"fixture","expires_in":3600,"user":{"id":"$owner","email":"$email"}}
        """.trimIndent()))
        server.enqueue(MockResponse().setBody("""{"id":"$owner"}""").setHeadersDelay(3, TimeUnit.SECONDS))
        server.enqueue(MockResponse().setResponseCode(204))
        compose.onNodeWithTag("SignInEmail").performTextReplacement(email)
        compose.onNodeWithText("Забыли пароль?").performScrollTo().performClick()
        compose.waitUntil(5000) { recoveryModel.state.value.email == email }
        compose.onNodeWithText("Отправить код").performScrollTo().performClick()
        compose.waitUntil(5000) { displays("Проверь почту") }
        compose.onNodeWithTag("Otp").performScrollTo().performClick().performTextReplacement("023456")
        compose.onNodeWithText("Подтвердить").performScrollTo().performSemanticsAction(SemanticsActions.OnClick)
        compose.waitUntil(5000) { compose.onNodeWithTag("RecoveryPassword").isDisplayed() }
        compose.onNodeWithTag("RecoveryPassword").performTextReplacement(password)
        compose.onNodeWithTag("RecoveryRepeated").performTextReplacement(password)
        compose.onNodeWithText("Сохранить пароль").performScrollTo().performClick()
        compose.onNodeWithText("Сохраняем пароль…").assertIsNotEnabled()
        capture("ss27-saving")
        compose.waitUntil(8000) { displays("Пароль изменён") }
        compose.onNodeWithText("Теперь можно войти в аккаунт с новым паролем.").assertIsDisplayed()
        compose.onNodeWithText("Перейти ко входу").assertIsDisplayed()
        capture("ss27-success-centered")
        assertTrue(recoveryModel.state.value.password.isEmpty() && recoveryModel.state.value.repeated.isEmpty())
        assertEquals(AccountSession.Guest, account.session.value)
    }

    @Test fun localRestoreAfterRestart() {
        val bridge = args.getString("ss25LocalCertificate")
        assumeNotNull(bridge)
        org.junit.Assume.assumeTrue(args.getString("ss26Restart") == "restore")
        stage.value = "restore"
        open(bridge = bridge)
        val email = "android-${UUID.randomUUID()}@example.test"
        val password = UUID.randomUUID().toString()
        val secondId = runBlocking {
            val owner = checkNotNull((account.currentUser() as? DomainResult.Success)?.value)
            assertTrue(account.session.value is AccountSession.Active)
            account.logout()
            assertEquals(AccountSession.Guest, account.session.value)
            assertTrue(account.register(email, password) is DomainResult.Success)
            assertEquals(AccountSession.Guest, account.session.value)
            val proof = EmailVerificationProof.Code(email, delivery(email))
            assertTrue(account.verifyEmail(EmailVerificationPurpose.SIGN_UP, proof) is DomainResult.Success)
            val second = checkNotNull((account.currentUser() as? DomainResult.Success)?.value)
            assertTrue(second.id != owner.id)
            account.logout()
            assertEquals(AccountSession.Guest, account.session.value)
            second.id
        }
        compose.runOnIdle { stage.value = "login" }
        enterSignIn(email, password)
        compose.waitUntil(15000) { stage.value == "done" }
        assertEquals(secondId, (account.session.value as AccountSession.Active).userId)
        runBlocking {
            assertEquals(secondId, (account.currentUser() as DomainResult.Success).value?.id)
            account.logout()
            assertEquals(AccountSession.Guest, account.session.value)
        }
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
