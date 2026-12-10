package com.xingheyuzhuan.shiguangschedule.ui.campus

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import org.jetbrains.compose.resources.vectorResource
import shiguangschedule.shared.generated.resources.*

@Composable
fun CampusChevron() {
    Icon(vectorResource(Res.drawable.chevron_right_24px), null,
        Modifier.size(20.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
fun CampusSearch(value: String, change: (String) -> Unit, hint: String,
                 modifier: Modifier = Modifier.fillMaxWidth(), submit: (() -> Unit)? = null) {
    val focus = LocalFocusManager.current
    val colors = MaterialTheme.colorScheme
    var erased by remember { mutableStateOf("") }
    LaunchedEffect(erased) {
        if (erased.isNotEmpty()) {
            kotlinx.coroutines.delay(5000)
            erased = ""
        }
    }
    TextField(value, { erased = ""; change(it) }, modifier.heightIn(min = 52.dp).semantics { contentDescription = hint },
        singleLine = true, textStyle = MaterialTheme.typography.bodyMedium,
        placeholder = { Text(hint, style = MaterialTheme.typography.bodyMedium) },
        leadingIcon = { Icon(vectorResource(Res.drawable.search_24px), null, Modifier.size(21.dp)) },
        trailingIcon = when {
            value.isNotEmpty() -> ({
                IconButton(onClick = { erased = value; change("") }) {
                    Icon(vectorResource(Res.drawable.close_24px), "清空搜索", Modifier.size(20.dp))
                }
            })
            erased.isNotEmpty() -> ({
                TextButton(onClick = { val old = erased; erased = ""; change(old) },
                    modifier = Modifier.semantics { contentDescription = "撤销清空搜索" }) { Text("撤销") }
            })
            else -> null
        },
        shape = MaterialTheme.shapes.large,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerHigh,
            unfocusedContainerColor = colors.surfaceContainer,
            unfocusedIndicatorColor = androidx.compose.ui.graphics.Color.Transparent),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { erased = ""; focus.clearFocus(); submit?.invoke() }))
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusPicker(heading: String, all: String, options: List<String>, selected: String,
                 close: () -> Unit, choose: (String) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(query, options, all) {
        val search = CampusQuery(query)
        (listOf("") + options).distinct().filter { search.matches(it.ifEmpty { all }) }
    }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberBottomSheetState(initialValue = SheetValue.Hidden, enabledValues = setOf(SheetValue.Hidden, SheetValue.Expanded))) {
        Column(Modifier.fillMaxWidth().imePadding().padding(horizontal = 18.dp)) {
            Text(heading, style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(bottom = 12.dp))
            if (options.size > 7 || query.isNotEmpty()) CampusSearch(query, { query = it }, "搜索" + heading)
            if (matches.isEmpty()) Text("没有匹配项，试试更短的关键词", Modifier.padding(vertical = 24.dp))
            key(query) {
                val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
                LazyVerticalGrid(columns = if (options.size > 7) GridCells.Adaptive(144.dp * scale) else GridCells.Fixed(1),
                    modifier = Modifier.heightIn(max = 580.dp), contentPadding = PaddingValues(vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    items(matches, key = { it }) { option ->
                        val checked = option == selected
                        Surface(shape = MaterialTheme.shapes.medium,
                            color = if (checked) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                            contentColor = if (checked) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurface) {
                            Row(Modifier.fillMaxWidth().selectable(checked, role = Role.RadioButton,
                                onClick = { choose(option) }).heightIn(min = 48.dp).padding(horizontal = 12.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically) {
                                Text(option.ifEmpty { all }, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                if (checked) Icon(vectorResource(Res.drawable.check_24px), null, Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CampusRefresh(busy: Boolean, modifier: Modifier, content: @Composable () -> Unit) {
    // Show a pull indicator only for a deliberate pull. A background sync must
    // not cover the first result or steal the user's scroll position.
    var pulled by remember { mutableStateOf(false) }
    LaunchedEffect(pulled, busy) {
        if (pulled && !busy) {
            kotlinx.coroutines.delay(360)
            pulled = false
        }
    }
    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = pulled, modifier = modifier,
        onRefresh = {
            if (!busy && !pulled) {
                pulled = true
                CampusHub.refresh()
            }
        }
    ) { content() }
}
