package com.saurlax.a13ngo.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.saurlax.a13ngo.ui.resources.*
import org.jetbrains.compose.resources.stringResource

/** Shared entry point used by both Android and desktop hosts. */
@Composable
fun A13nGoWorkspace(api: ChatUiApi, workspaceLabel: String = stringResource(Res.string.local_workspace), modifier: Modifier = Modifier) {
    WorkspaceUi(rememberChatSession(api), workspaceLabel, modifier)
}
