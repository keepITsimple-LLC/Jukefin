// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.detail.dune

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.foundation.text.appendInlineContent
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import coil3.compose.AsyncImage
import com.github.damontecres.wholphin.R
import com.github.damontecres.wholphin.data.ChosenStreams
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.ui.components.rememberLogoUrl
import com.github.damontecres.wholphin.ui.components.rememberQuickDetailsContentMap
import com.github.damontecres.wholphin.ui.formatDuration
import com.github.damontecres.wholphin.ui.formatTime
import com.github.damontecres.wholphin.ui.getDateFormatter
import com.github.damontecres.wholphin.ui.logCoilError
import com.github.damontecres.wholphin.ui.playOnClickSound
import com.github.damontecres.wholphin.ui.playSoundOnFocus
import com.github.damontecres.wholphin.ui.roundMinutes
import com.github.damontecres.wholphin.ui.theme.colors.DuneColors
import com.github.damontecres.wholphin.ui.util.LocalClock
import org.jellyfin.sdk.model.api.BaseItemKind
import org.jellyfin.sdk.model.api.MediaStreamType
import org.jellyfin.sdk.model.api.PersonKind
import org.jellyfin.sdk.model.extensions.ticks
import java.util.Locale
import kotlin.time.Duration

/**
 * Text sizes and positions of DUNE's detail screen.
 *
 * Source: DUNE (Sam42a/DUNE, GPL-2.0) res/layout/view_row_details.xml and
 * MyDetailsOverviewRowPresenter.kt. Positions are relative to the page content, which already
 * has the header's 48 dp top padding.
 */
object DuneHeaderStyle {
    /** Extra space above the title so it sits about 80 dp below the screen top */
    val titleTopPadding = 24.dp
    val titleSize = 26.sp
    val titleLineHeight = 32.sp
    /** DUNE uses 700 dp, but its logo column starts 254 dp before the right edge; stay left of it */
    val titleMaxWidth = 620.dp
    val infoSize = 14.sp
    val mediaSize = 12.sp
    val summarySize = 16.sp
    val summaryLineHeight = 20.sp
    const val SUMMARY_MAX_LINES = 4
    val summaryWidth = 592.dp
    val summaryBackground = Color(0x49504E4E)
    val summaryFocusedBackground = DuneColors.buttonHighlight
    val logoMaxWidth = 240.dp
    val logoMaxHeight = 100.dp
    val logoTopPadding = 96.dp
    val logoEndPadding = 24.dp
    val textColor = Color.White
    val secondaryTextColor = Color.White.copy(alpha = 0.85f)
}

/**
 * The DUNE detail header shared by the movie, series and episode pages: title as text
 * top-left, genres, merged info line, bold media line with ratings, the summary box, and the logo
 * on the right. The page's action buttons and rows follow below it, unchanged.
 */
@Composable
fun DuneDetailHeader(
    item: BaseItem,
    chosenStreams: ChosenStreams?,
    showLogo: Boolean,
    overviewOnClick: () -> Unit,
    bringIntoViewRequester: BringIntoViewRequester,
    modifier: Modifier = Modifier,
) {
    val resources = LocalResources.current
    val context = LocalContext.current
    val dto = item.data
    val type = item.type

    val directedBy = stringResource(R.string.dune_detail_directed_by)
    val runs = stringResource(R.string.dune_detail_runs)
    val ends = stringResource(R.string.dune_detail_ends)
    val studio = stringResource(R.string.dune_detail_studio)

    val now by LocalClock.current.now
    val remaining = item.timeRemainingOrRuntime
    val endsAt =
        if (type != BaseItemKind.SERIES && remaining != null && remaining > Duration.ZERO) {
            formatTime(context, now.plusSeconds(remaining.inWholeSeconds))
        } else {
            null
        }
    val runtime =
        remember(dto.runTimeTicks) {
            dto.runTimeTicks
                ?.ticks
                ?.roundMinutes
                ?.takeIf { it > Duration.ZERO }
                ?.let { resources.formatDuration(it) }
        }
    val infoLine =
        remember(item, runtime, endsAt) {
            val people = dto.people.orEmpty()
            val parts =
                if (type == BaseItemKind.SERIES) {
                    listOf(
                        studio to DuneDetailFormat.names(dto.studios?.take(2)?.map { it.name }),
                        runs to runtime,
                    )
                } else {
                    listOf(
                        directedBy to DuneDetailFormat.names(people.filter { it.type == PersonKind.DIRECTOR }.map { it.name }),
                        runs to runtime,
                        ends to endsAt,
                    )
                }
            DuneDetailFormat.infoLine(parts)
        }
    val genreLine =
        remember(item) {
            if (type == BaseItemKind.EPISODE) dto.seriesName else DuneDetailFormat.genres(dto.genres)
        }
    val mediaLabel =
        remember(item, chosenStreams) {
            val video =
                chosenStreams?.videoStream
                    ?: dto.mediaSources
                        ?.firstOrNull()
                        ?.mediaStreams
                        ?.firstOrNull { it.type == MediaStreamType.VIDEO }
            val audio =
                chosenStreams?.audioStream?.stream
                    ?: dto.mediaSources
                        ?.firstOrNull()
                        ?.mediaStreams
                        ?.firstOrNull { it.type == MediaStreamType.AUDIO }
            DuneDetailFormat.mediaLabel(video, audio)
        }
    val ratingStyle = TextStyle(fontSize = DuneHeaderStyle.infoSize, color = DuneHeaderStyle.textColor)
    val inlineContent = rememberQuickDetailsContentMap(ratingStyle)
    val ratings =
        remember(item, mediaLabel) {
            buildRatings(item, separatorFirst = mediaLabel != null)
        }

    Box(modifier = modifier) {
        Column(
            verticalArrangement = Arrangement.spacedBy(0.dp),
            modifier =
                Modifier
                    .padding(start = 8.dp, top = DuneHeaderStyle.titleTopPadding)
                    .fillMaxWidth(),
        ) {
            Text(
                text = dto.name ?: "",
                fontSize = DuneHeaderStyle.titleSize,
                lineHeight = DuneHeaderStyle.titleLineHeight,
                fontWeight = FontWeight.Bold,
                color = DuneHeaderStyle.textColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.widthIn(max = DuneHeaderStyle.titleMaxWidth),
            )
            genreLine?.let {
                Text(
                    text = it,
                    fontSize = DuneHeaderStyle.infoSize,
                    color = DuneHeaderStyle.textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 12.dp).widthIn(max = DuneHeaderStyle.titleMaxWidth),
                )
            }
            infoLine?.let {
                Text(
                    text = it,
                    fontSize = DuneHeaderStyle.infoSize,
                    color = DuneHeaderStyle.textColor,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier =
                        Modifier
                            .padding(top = if (genreLine == null) 12.dp else 6.dp)
                            .widthIn(max = DuneHeaderStyle.titleMaxWidth),
                )
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(0.dp),
                modifier = Modifier.padding(top = 10.dp, bottom = 6.dp).heightIn(min = 25.dp),
            ) {
                mediaLabel?.let {
                    Text(
                        text = it,
                        fontSize = DuneHeaderStyle.mediaSize,
                        fontWeight = FontWeight.Bold,
                        color = DuneHeaderStyle.textColor,
                        maxLines = 1,
                    )
                }
                if (ratings.isNotEmpty()) {
                    Text(
                        text = ratings,
                        style = ratingStyle,
                        inlineContent = inlineContent,
                        maxLines = 1,
                    )
                }
                dto.officialRating?.takeIf { it.isNotBlank() }?.let {
                    Text(
                        text = it,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = DuneHeaderStyle.textColor,
                        maxLines = 1,
                        modifier =
                            Modifier
                                .padding(start = 8.dp)
                                .background(Color.White.copy(alpha = 0.2f), RoundedCornerShape(3.dp))
                                .border(1.dp, Color.White.copy(alpha = 0.5f), RoundedCornerShape(3.dp))
                                .padding(horizontal = 4.dp, vertical = 1.dp),
                    )
                }
            }
            dto.overview?.takeIf { it.isNotBlank() }?.let { overview ->
                DuneSummary(
                    overview = overview,
                    onClick = overviewOnClick,
                    bringIntoViewRequester = bringIntoViewRequester,
                )
            }
        }
        if (showLogo) {
            DuneHeaderLogo(
                item = item,
                modifier =
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(top = DuneHeaderStyle.logoTopPadding, end = DuneHeaderStyle.logoEndPadding),
            )
        }
    }
}

/**
 * The rating part of the media line: " •  ★ 6.5  🍅 78%  Jul 26, 1985" (with S1:E9 for episodes)
 */
private fun buildRatings(
    item: BaseItem,
    separatorFirst: Boolean,
): AnnotatedString {
    val body =
        buildAnnotatedString {
            appendRatings(item)
        }
    if (body.isEmpty() || !separatorFirst) return body
    return buildAnnotatedString {
        append("  •  ")
        append(body)
    }
}

private fun AnnotatedString.Builder.appendRatings(item: BaseItem) {
    val dto = item.data
    run {
        dto.communityRating?.let {
            appendInlineContent(id = "star")
            append(" ")
            append(String.format(Locale.getDefault(), "%.1f", it))
            append("  ")
        }
        dto.criticRating?.let {
            appendInlineContent(id = if (it >= 60f) "fresh" else "rotten")
            append(" ")
            append("${it.toInt()}%")
            append("  ")
        }
        if (item.type == BaseItemKind.EPISODE) {
            DuneDetailFormat.seasonEpisode(dto.parentIndexNumber, dto.indexNumber)?.let {
                append(it)
                append("  ")
            }
        }
        val date =
            if (item.type == BaseItemKind.SERIES) {
                dto.productionYear?.toString()
            } else {
                dto.premiereDate?.let { getDateFormatter().format(it) } ?: dto.productionYear?.toString()
            }
        date?.let { append(it) }
    }
}

@Composable
private fun DuneSummary(
    overview: String,
    onClick: () -> Unit,
    bringIntoViewRequester: BringIntoViewRequester,
) {
    val context = LocalContext.current
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    LaunchedEffect(focused) {
        if (focused) bringIntoViewRequester.bringIntoView()
    }
    Box(
        modifier =
            Modifier
                .widthIn(max = DuneHeaderStyle.summaryWidth)
                .background(
                    if (focused) DuneHeaderStyle.summaryFocusedBackground else DuneHeaderStyle.summaryBackground,
                    RoundedCornerShape(4.dp),
                ).playSoundOnFocus(true)
                .clickable(
                    interactionSource = interactionSource,
                    indication = LocalIndication.current,
                ) {
                    playOnClickSound(context)
                    onClick.invoke()
                },
    ) {
        Text(
            text = overview,
            fontSize = DuneHeaderStyle.summarySize,
            lineHeight = DuneHeaderStyle.summaryLineHeight,
            fontWeight = FontWeight.Light,
            color = DuneHeaderStyle.secondaryTextColor,
            textAlign = TextAlign.Justify,
            maxLines = DuneHeaderStyle.SUMMARY_MAX_LINES,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 6.dp, top = 4.dp, bottom = 4.dp, end = 14.dp),
        )
    }
}

@Composable
private fun DuneHeaderLogo(
    item: BaseItem,
    modifier: Modifier = Modifier,
) {
    val logoUrl = rememberLogoUrl(item)
    var error by remember(logoUrl) { mutableStateOf(false) }
    if (logoUrl != null && !error) {
        AsyncImage(
            model = logoUrl,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            alignment = Alignment.CenterEnd,
            onError = {
                logCoilError(logoUrl, it.result)
                error = true
            },
            modifier =
                modifier
                    .widthIn(max = DuneHeaderStyle.logoMaxWidth)
                    .heightIn(max = DuneHeaderStyle.logoMaxHeight),
        )
    }
}
