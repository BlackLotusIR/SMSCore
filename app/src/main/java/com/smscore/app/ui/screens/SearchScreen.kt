package com.smscore.app.ui.screens

import com.smscore.app.ui.components.oneLine
import com.smscore.app.ui.components.forContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation.NavController
import com.smscore.app.R
import com.smscore.app.data.Conversation
import com.smscore.app.data.SearchResult
import com.smscore.app.ui.Routes
import com.smscore.app.ui.components.SectionHeader
import com.smscore.app.ui.components.app
import com.smscore.app.ui.components.shortTime
import com.smscore.guard.TextNormalizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/** Searches conversation names/numbers and message text. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SearchScreen(nav: NavController) {
    val ctx = LocalContext.current
    var query by remember { mutableStateOf("") }
    var threads by remember { mutableStateOf(emptyList<Conversation>()) }
    var results by remember { mutableStateOf(emptyList<SearchResult>()) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(query) {
        delay(250)
        val q = query.trim()
        if (q.length < 2) { threads = emptyList(); results = emptyList(); return@LaunchedEffect }
        withContext(Dispatchers.IO) {
            val nq = TextNormalizer.normalize(q)
            threads = app.sms.conversations().filter { c ->
                TextNormalizer.normalize(c.title).contains(nq) || c.addresses.any { it.contains(q) }
            }
            results = app.sms.search(q)
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = { IconButton({ nav.popBackStack() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.action_back)) } },
                title = {
                    TextField(
                        query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus),
                        placeholder = { Text(stringResource(R.string.search_hint)) }, singleLine = true,
                        colors = TextFieldDefaults.colors(focusedContainerColor = Color.Transparent, unfocusedContainerColor = Color.Transparent),
                    )
                },
            )
        },
    ) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding)) {
            if (threads.isNotEmpty()) item { SectionHeader(stringResource(R.string.search_conversations)) }
            items(threads, key = { "t" + it.threadId }) { c ->
                Column(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.thread(c.threadId)) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(c.title, style = MaterialTheme.typography.titleSmall)
                    Text(c.snippet, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall.forContent(c.snippet))
                }
            }
            if (results.isNotEmpty()) item { SectionHeader(stringResource(R.string.search_messages)) }
            items(results, key = { "m" + it.message.key }) { r ->
                Column(Modifier.fillMaxWidth().clickable { nav.navigate(Routes.thread(r.message.threadId)) }.padding(horizontal = 16.dp, vertical = 10.dp)) {
                    Text(r.conversationTitle + " · " + shortTime(ctx, r.message.date), style = MaterialTheme.typography.titleSmall)
                    Text(r.message.body.oneLine(), maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium.forContent(r.message.body))
                }
            }
            if (query.trim().length >= 2 && threads.isEmpty() && results.isEmpty()) item {
                Text(stringResource(R.string.search_none), Modifier.padding(24.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
