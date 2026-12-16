package com.soundscape.app.navigation

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavHostController
import androidx.navigation.compose.composable
import coil3.ImageLoader
import coil3.compose.AsyncImage
import com.soundscape.app.core.domain.model.MediaImageRequest
import com.soundscape.app.core.domain.model.MediaObjectType
import com.soundscape.app.core.domain.model.PublicProfile
import com.soundscape.app.core.domain.model.UserProfile
import com.soundscape.app.core.domain.model.hasGeneratedName
import com.soundscape.app.presentation.R
import com.soundscape.app.presentation.profile.ConfirmationExit
import com.soundscape.app.presentation.profile.EmailConfirmation
import com.soundscape.app.presentation.profile.EmailConfirmationScreen
import com.soundscape.app.presentation.profile.LocalProfilePhoto
import com.soundscape.app.presentation.profile.PersonalProfileActions
import com.soundscape.app.presentation.profile.PersonalProfileScreen
import com.soundscape.app.presentation.profile.ProfileEditorActions
import com.soundscape.app.presentation.profile.ProfileEditorScreen
import com.soundscape.app.presentation.profile.ProfileLoad
import com.soundscape.app.presentation.profile.ProfileMaterialScreen
import com.soundscape.app.presentation.profile.ProfileSection
import com.soundscape.app.presentation.profile.ProfileSignInScreen
import com.soundscape.app.presentation.profile.ProfileViewModel
import com.soundscape.app.presentation.profile.PublicProfileScreen
import com.soundscape.app.presentation.profile.RecoveryScreen
import com.soundscape.app.presentation.profile.RecoveryViewModel
import com.soundscape.app.presentation.profile.RegistrationScreen
import com.soundscape.app.presentation.profile.RegistrationViewModel
import com.soundscape.app.presentation.profile.SignInActions
import com.soundscape.app.presentation.profile.SignInPhase
import com.soundscape.app.presentation.profile.SignInViewModel
import com.soundscape.app.presentation.settings.SettingsPage
import java.util.UUID

internal object ProfileNavigation {
    const val Own = "profile"
    const val Edit = "profile/edit"
    const val Public = "profile/public/{profileId}"
    const val Material = "profile/public/{profileId}/{kind}/{materialId}"
    const val Confirm = "profile/confirm-email"
    const val Register = "profile/register"
    const val SignIn = "profile/sign-in"
    const val Recovery = "profile/recovery"
    const val Section = "profile/section/{section}"

    fun public(id: UUID) = "profile/public/$id"

    fun material(owner: UUID, id: UUID, playlist: Boolean): String =
        if (playlist) playlistViewerRoute(id, AppDestination.Library.route)
        else "profile/public/$owner/pin/$id"

    fun section(section: String) = "profile/section/$section"
}

internal fun NavGraphBuilder.installProfileRoutes(
    controller: NavHostController,
    imageLoader: ImageLoader?,
    personalContent: @Composable ((() -> Unit) -> Unit)?,
    journeyPlayer: com.soundscape.app.playback.PlaybackViewModel? = null,
    journeyChrome: @Composable (@Composable () -> Unit) -> Unit = { it() },
    profileChrome: @Composable (@Composable () -> Unit) -> Unit = { it() },
) {
    fun profileScreen(route: String, content: @Composable (NavBackStackEntry) -> Unit) {
        composable(route) { entry -> profileChrome { ProfilePhotos(imageLoader) { content(entry) } } }
    }
    val back: () -> Unit = { controller.popBackStack() }
    val signIn: () -> Unit = { controller.openProfileRoute(ProfileNavigation.SignIn) }
    profileScreen(ProfileNavigation.Own) { entry ->
        if (personalContent != null) {
            personalContent(back)
        } else {
            val model: ProfileViewModel = hiltViewModel()
            val state by model.own.collectAsStateWithLifecycle()
            val updated by entry.savedStateHandle.getStateFlow("profileUpdated", false).collectAsStateWithLifecycle()
            LaunchedEffect(updated) {
                if (updated) {
                    entry.savedStateHandle["profileUpdated"] = false
                    model.showSavedProfile()
                }
            }
            PersonalProfileScreen(state, PersonalProfileActions(
                back = back,
                settings = { controller.openProfileRoute(SettingsPage.Overview.route) },
                edit = { controller.openProfileRoute(ProfileNavigation.Edit) },
                publicView = { controller.openProfileRoute(ProfileNavigation.public(it)) },
                openSection = { controller.openProfileSection(it) },
                logout = {
                    model.signOut { if (controller.currentDestination?.route == ProfileNavigation.Own) signIn() }
                },
                signIn = signIn,
                retry = model::reload,
            ), privateEmail = ownProfileEmail(model, (state as? ProfileLoad.Content)?.takeUnless { it.offline }?.data))
        }
    }
    profileScreen(ProfileNavigation.Public) {
        val model: ProfileViewModel = hiltViewModel()
        val state by model.public.collectAsStateWithLifecycle()
        val user = (state as? ProfileLoad.Content)?.takeUnless { it.offline }?.data?.user
        val preview = state.withPreviewName(ownProfileEmail(model, user))
        PublicProfileScreen(preview, back, model::reload) { owner, id, playlist ->
            controller.openProfileRoute(ProfileNavigation.material(owner, id, playlist))
        }
    }
    composable(ProfileNavigation.Material) { entry ->
        val model: ProfileViewModel = hiltViewModel()
        val state by model.material.collectAsStateWithLifecycle()
        ProfileMaterialScreen(state, entry.arguments?.getString("kind") == "playlist", back, model::reload)
    }
    composable(ProfileNavigation.Edit) {
        ProfilePhotos(imageLoader) { EditProfileRoute(imageLoader, back, signIn, controller::finishProfileEdit) }
    }
    installAccountRoutes(controller)
    installJourneyRoutes(controller, journeyPlayer, journeyChrome)
    composable(ProfileNavigation.Section) { entry ->
        val name = entry.arguments?.getString("section")
        val section = ProfileSection.entries.firstOrNull { it.name == name }
        if (section == ProfileSection.History) ListeningHistoryRoute(back)
        else PendingScreen(stringResource(section?.title ?: R.string.profile_settings), back)
    }
}

private fun NavHostController.finishProfileEdit() {
    previousBackStackEntry?.savedStateHandle?.set("profileUpdated", true)
    popBackStack()
}

internal fun ProfileLoad<PublicProfile>.withPreviewName(email: String?): ProfileLoad<PublicProfile> {
    if (this !is ProfileLoad.Content || offline || !data.user.hasGeneratedName()) return this
    val name = email?.substringBefore('@', "")?.trim()?.takeIf { it.isNotEmpty() }
    return name?.let { copy(data = data.copy(user = data.user.copy(displayName = it))) } ?: this
}

@Composable
private fun ownProfileEmail(model: ProfileViewModel, profile: UserProfile?): String? {
    if (profile == null || !profile.hasGeneratedName()) return null
    val owner by model.accountId.collectAsStateWithLifecycle()
    val identity by model.signInIdentity.collectAsStateWithLifecycle()
    return identity?.takeIf { owner == profile.id }?.let { current ->
        key(owner, current, profile.displayName) {
            val email by produceState<String?>(null, model) {
                value = model.loadPrivateEmail(profile, current)
            }
            email
        }
    }
}

private fun NavHostController.openProfileSection(section: ProfileSection) =
    openProfileRoute(
        when (section) {
            ProfileSection.Library -> AppDestination.Library.route
            ProfileSection.History -> LISTENING_HISTORY_ROUTE
            ProfileSection.Diary -> DIARY_ROUTE
            ProfileSection.Journeys -> JOURNEYS_ROUTE
        },
    )

internal fun NavHostController.openProfileRoute(route: String) {
    navigate(route) { launchSingleTop = true }
}

@Composable
private fun ProfilePhotos(loader: ImageLoader?, content: @Composable () -> Unit) {
    val photo: @Composable (UserProfile) -> Unit = { profile ->
        if (loader != null) {
            key(profile.id, profile.avatarVersion) {
                AsyncImage(
                    model = MediaImageRequest(MediaObjectType.PROFILE, profile.id),
                    imageLoader = loader, contentDescription = null,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
                )
            }
        }
    }
    CompositionLocalProvider(LocalProfilePhoto provides photo, content = content)
}

@Composable
private fun EditProfileRoute(imageLoader: ImageLoader?, back: () -> Unit, signIn: () -> Unit, onSaved: () -> Unit) {
    val model: ProfileViewModel = hiltViewModel()
    val load by model.own.collectAsStateWithLifecycle()
    val state by model.editor.collectAsStateWithLifecycle()
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        model.finishAvatarSelection(uri?.toString())
    }
    LaunchedEffect(state?.saved) {
        if (state?.saved == true) onSaved()
    }
    ProfileEditorScreen(
        load, state, ProfileEditorActions(
            back = back, retry = model::reload, signIn = signIn, name = model::editName, bio = model::editBio,
            pickAvatar = {
                model.beginAvatarSelection()
                pick.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            removeAvatar = { model.editAvatar(null) }, save = model::save,
        ),
    ) { uri ->
        if (imageLoader != null) {
            AsyncImage(
                model = Uri.parse(uri), imageLoader = imageLoader, contentDescription = null,
                modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop,
            )
        }
    }
}

internal fun NavGraphBuilder.installAccountRoutes(
    controller: NavHostController,
    signIn: @Composable (NavBackStackEntry) -> SignInViewModel = { hiltViewModel(it) },
    registration: @Composable (NavBackStackEntry) -> RegistrationViewModel = { hiltViewModel(it) },
    recovery: @Composable (NavBackStackEntry) -> RecoveryViewModel = { hiltViewModel(it) },
) {
    composable(ProfileNavigation.SignIn) { entry ->
        ProfileSignInRoute(controller, signIn(entry))
    }
    installRegistrationRoutes(controller, { signIn(it).confirmation }, registration)
    composable(ProfileNavigation.Recovery) { entry ->
        val parent = remember(entry) { controller.previousBackStackEntry }
        val origin = if (parent?.destination?.route == ProfileNavigation.SignIn) signIn(parent) else null
        val model = recovery(entry)
        LaunchedEffect(model, origin) { model.prefill(origin?.state?.value?.email.orEmpty()) }
        RecoveryScreen(model) {
            if (controller.currentBackStackEntry == entry) {
                model.cancel()
                if (!controller.popBackStack(ProfileNavigation.SignIn, false)) {
                    controller.navigate(ProfileNavigation.SignIn) {
                        popUpTo(ProfileNavigation.Recovery) { inclusive = true }
                        launchSingleTop = true
                    }
                }
            }
        }
    }
}

internal fun NavGraphBuilder.installRegistrationRoutes(
    controller: NavHostController,
    signInConfirmation: (@Composable (NavBackStackEntry) -> EmailConfirmation)? = null,
    registration: @Composable (NavBackStackEntry) -> RegistrationViewModel,
) {
    composable(ProfileNavigation.Register) { entry ->
        val model = registration(entry)
        RegistrationScreen(model, {
            if (controller.currentDestination?.route == ProfileNavigation.Register) controller.popBackStack()
        }) { pending ->
            model.clearForm()
            model.confirmation.begin(pending)
            controller.openProfileRoute(ProfileNavigation.Confirm)
        }
    }
    composable(ProfileNavigation.Confirm) { entry ->
        val parent = remember(entry) { controller.previousBackStackEntry }
        val confirmation = when (parent?.destination?.route) {
            ProfileNavigation.Register -> registration(parent).confirmation
            ProfileNavigation.SignIn -> signInConfirmation?.invoke(parent)
            else -> null
        }
        if (confirmation == null) {
            LaunchedEffect(entry) {
                if (controller.currentBackStackEntry == entry) controller.popBackStack()
            }
        } else {
            EmailConfirmationScreen(confirmation) { destination ->
                if (controller.currentBackStackEntry == entry) {
                    confirmation.clear()
                    when (destination) {
                        ConfirmationExit.Edit -> controller.popBackStack()
                        ConfirmationExit.Login -> controller.popBackStack(ProfileNavigation.SignIn, false)
                        ConfirmationExit.Finished -> controller.popBackStack(ProfileNavigation.SignIn, true)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProfileSignInRoute(controller: NavHostController, model: SignInViewModel) {
    val form by model.state.collectAsStateWithLifecycle()
    val exit = {
        if (controller.currentDestination?.route == ProfileNavigation.SignIn) {
            model.clear()
            controller.popBackStack()
        }
        Unit
    }
    LaunchedEffect(form.phase) {
        if (form.phase == SignInPhase.SignedIn) exit()
    }
    ProfileSignInScreen(form, SignInActions(
        back = exit,
        editEmail = model::editEmail,
        editPassword = model::editPassword,
        togglePassword = model::togglePassword,
        submit = model::submit,
        register = {
            if (controller.currentDestination?.route == ProfileNavigation.SignIn) {
                model.clear()
                controller.openProfileRoute(ProfileNavigation.Register)
            }
        },
        confirm = {
            if (controller.currentDestination?.route == ProfileNavigation.SignIn && model.prepareConfirmation()) {
                controller.openProfileRoute(ProfileNavigation.Confirm)
            }
        },
        recover = {
            if (controller.currentDestination?.route == ProfileNavigation.SignIn && model.prepareRecovery()) {
                controller.openProfileRoute(ProfileNavigation.Recovery)
            }
        },
    ))
}
