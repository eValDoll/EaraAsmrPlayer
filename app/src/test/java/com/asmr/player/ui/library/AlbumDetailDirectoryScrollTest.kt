package com.asmr.player.ui.library

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollToIndexAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.asmr.player.ui.createEaraComposeRule
import com.asmr.player.ui.theme.AsmrPlayerTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class AlbumDetailDirectoryScrollTest {
    @get:Rule
    val compose = createEaraComposeRule()

    @Test
    fun innerDirectoryKeepsScrollWhenOuterListRecyclesItAndResetsForDifferentPath() {
        val currentPath = mutableStateOf("")
        val folders = List(30) { index -> DirectoryFolderItem("folder$index", "Folder $index") }

        compose.setContent {
            AsmrPlayerTheme {
                LazyColumn(Modifier.size(360.dp, 520.dp).testTag("outer")) {
                    item(key = "directory") {
                        Box(Modifier.testTag("directory")) {
                            DirectoryBrowserPanel(
                                panelKey = "album",
                                currentPath = currentPath.value,
                                breadcrumbs = emptyList(),
                                batchTargets = emptyList(),
                                folders = folders,
                                files = emptyList(),
                                onNavigate = { currentPath.value = it },
                                onAddToFavorites = {},
                                onOpenBatchPlaylistPicker = {},
                                onAddMediaItemsToQueue = {},
                                animateIntro = false,
                                folderKeyPrefix = "folder",
                                fileKeyPrefix = "file"
                            ) { _, _, _, _, _, _ -> }
                        }
                    }
                    item { Spacer(Modifier.height(1000.dp)) }
                    item { Spacer(Modifier.height(600.dp)) }
                }
            }
        }

        val inner = compose.onNode(
            hasScrollToIndexAction() and hasAnyAncestor(hasTestTag("directory")),
            useUnmergedTree = true
        )
        inner.performScrollToIndex(29)
        compose.onNodeWithText("Folder 29").assertIsDisplayed()

        compose.onNodeWithTag("outer").performScrollToIndex(2)
        compose.onNodeWithTag("outer").performScrollToIndex(0)
        compose.onNodeWithText("Folder 29").assertIsDisplayed()

        compose.runOnIdle { currentPath.value = "folder0" }
        compose.onNodeWithText("Folder 0").assertIsDisplayed()
    }
}
