package com.mercury.yktwx.ui.pages

import com.mercury.yktwx.ui.components.AppCard as Card
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.mercury.yktwx.platform.currentPlatformContext
import com.mercury.yktwx.platform.PlatformContext
import com.mercury.yktwx.platform.platformOpenUrl
import com.mercury.yktwx.platform.platformShowToast
import com.mercury.yktwx.shared.resources.Res
import com.mercury.yktwx.shared.resources.about_reference_projects
import com.mercury.yktwx.shared.resources.about_references_description
import com.mercury.yktwx.shared.resources.link_open_failed
import com.mercury.yktwx.ui.components.SectionTitle
import com.mercury.yktwx.ui.components.ContentPlaceholder
import com.mikepenz.aboutlibraries.Libs
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlin.concurrent.Volatile
import org.jetbrains.compose.resources.stringResource
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Surface
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.squircle.squircleSurface
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal data class ReferenceProject(
    val id: Int,
    val name: String,
    val url: String,
    val developers: String,
    val licenses: String?,
) {
    val summary: String?
        get() = listOfNotNull(licenses, developers.takeIf(String::isNotBlank))
            .joinToString(" | ")
            .takeIf(String::isNotBlank)
}

@Composable
fun ReferencesPage(
    modifier: Modifier = Modifier,
    contentPadding: PaddingValues = PaddingValues(0.dp),
    listState: LazyListState = rememberLazyListState(),
) {
    val context = currentPlatformContext()
    val linkOpenFailed = stringResource(Res.string.link_open_failed)
    val referenceProjects by produceState(referenceCache.current, context) {
        value = referenceCache.load { referenceCatalogJson(context) }
    }
    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().testTag("references-page-list"),
        contentPadding = PaddingValues(
            top = contentPadding.calculateTopPadding() + 12.dp,
            bottom = contentPadding.calculateBottomPadding() + 12.dp,
            start = 16.dp,
            end = 16.dp,
        ),
    ) {
        item(key = "description", contentType = "description") {
            Card(modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Text(
                    text = stringResource(Res.string.about_references_description),
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 16.dp),
                    fontSize = MiuixTheme.textStyles.body2.fontSize,
                    color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                )
            }
        }
        item(key = "heading", contentType = "heading") {
            SectionTitle(stringResource(Res.string.about_reference_projects))
        }
        val projects = referenceProjects
        if (projects == null) {
            items(5, key = { "loading-$it" }, contentType = { "loading" }) { index ->
                ReferenceRowSurface(index, 5) {
                    Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp)) {
                        ContentPlaceholder(Modifier.fillMaxWidth(.7f).height(20.dp))
                        Spacer(Modifier.height(8.dp))
                        ContentPlaceholder(Modifier.fillMaxWidth(.45f).height(14.dp))
                    }
                }
            }
        } else {
            itemsIndexed(projects, key = { _, project -> project.id }, contentType = { _, _ -> "project" }) { index, project ->
                ReferenceRowSurface(index, projects.size) {
                    BasicComponent(
                        title = project.name,
                        summary = project.summary,
                        onClick = { context.openLink(project.url, linkOpenFailed) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ReferenceRowSurface(index: Int, count: Int, content: @Composable () -> Unit) {
    val first = index == 0
    val last = index == count - 1
    val colors = CardDefaults.defaultColors()
    val modifier = if (first || last) {
        val radius = CardDefaults.CornerRadius
        Modifier.squircleSurface(
            color = colors.color,
            topStart = if (first) radius else 0.dp,
            topEnd = if (first) radius else 0.dp,
            bottomStart = if (last) radius else 0.dp,
            bottomEnd = if (last) radius else 0.dp,
        )
    } else {
        Modifier
    }
    Surface(
        modifier = Modifier.fillMaxWidth().then(modifier),
        color = if (first || last) Color.Transparent else colors.color,
        contentColor = colors.contentColor,
        content = content,
    )
}

private fun parseReferenceProjects(json: String): List<ReferenceProject> =
    Libs.Builder()
        .withJson(json)
        .build()
        .libraries
        .mapIndexedNotNull { index, library ->
            val url = library.website?.takeIf { it.isNotBlank() }
                ?: library.scm?.url?.takeIf { it.isNotBlank() }
            url?.let {
                ReferenceProject(
                    id = index,
                    name = library.name,
                    url = it,
                    developers = library.developers
                        .mapNotNull { developer -> developer.name?.takeIf(String::isNotBlank) }
                        .joinToString()
                        .ifBlank { library.organization?.name.orEmpty() },
                    licenses = library.licenses
                        .map { license -> license.name }
                        .filter(String::isNotBlank)
                        .sortedWith(String.CASE_INSENSITIVE_ORDER)
                        .joinToString()
                        .takeIf(String::isNotBlank),
                )
            }
        }
        .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })

internal expect fun referenceCatalogJson(context: PlatformContext): String

/** APK metadata is immutable; cache values, without retaining an Activity or localized fallback. */
private val referenceCache = ReferenceProjectCache()

internal class ReferenceProjectCache {
    private val mutex = Mutex()

    @Volatile
    private var cached: List<ReferenceProject>? = null

    val current: List<ReferenceProject>? get() = cached

    suspend fun load(read: () -> String): List<ReferenceProject> = mutex.withLock {
        cached ?: withContext(Dispatchers.IO) {
            try {
                parseReferenceProjects(read())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
        }?.also { cached = it } ?: emptyList()
    }
}

private fun PlatformContext.openLink(url: String, failMessage: String) {
    platformOpenUrl(this, url) { opened -> if (!opened) platformShowToast(this, failMessage) }
}
