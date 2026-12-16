package com.soundscape.app

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.soundscape.app.navigation.DIARY_EDITOR_ROUTE
import com.soundscape.app.navigation.DIARY_ENTRY_EDITED
import com.soundscape.app.navigation.DIARY_ROUTE
import com.soundscape.app.navigation.diaryEditorRoute
import com.soundscape.app.navigation.finishDiaryEdit
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class DiaryEditorNavigationTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    @Test fun localSaveReturnsToDraftAndServerSaveRefreshesSameEntry() {
        lateinit var controller: NavHostController
        val id = UUID.randomUUID()
        compose.setContent {
            controller = rememberNavController()
            NavHost(controller, startDestination = DIARY_ROUTE) {
                composable(DIARY_ROUTE) {}
                composable("$DIARY_ROUTE/{entryId}") {}
                composable(DIARY_EDITOR_ROUTE) {}
            }
        }
        compose.runOnIdle {
            controller.navigate("$DIARY_ROUTE/$id")
            controller.navigate(diaryEditorRoute(id))
            assertEquals(id.toString(), controller.currentBackStackEntry?.arguments?.getString("entryId"))
            controller.finishDiaryEdit(local = false)
            val detail = requireNotNull(controller.currentBackStackEntry)
            assertEquals(id.toString(), detail.arguments?.getString("entryId"))
            assertEquals(true, detail.savedStateHandle.get<Boolean>(DIARY_ENTRY_EDITED))
            controller.navigate(diaryEditorRoute(id))
            controller.finishDiaryEdit(local = true)
            assertEquals(DIARY_ROUTE, controller.currentDestination?.route)
        }
    }
}
