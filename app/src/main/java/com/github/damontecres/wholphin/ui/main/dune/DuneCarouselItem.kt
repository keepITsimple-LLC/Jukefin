// Jukefin fork: added or modified 2026-12-20. See CHANGES.md.
package com.github.damontecres.wholphin.ui.main.dune

import androidx.compose.runtime.Immutable
import com.github.damontecres.wholphin.data.model.BaseItem
import com.github.damontecres.wholphin.services.ImageUrlService
import org.jellyfin.sdk.model.api.BaseItemDto
import org.jellyfin.sdk.model.api.ImageType
import java.util.UUID

/**
 * One slide of the DUNE featured carousel.
 *
 * Ported from DUNE (Sam42a/DUNE, GPL-2.0)
 * app/src/main/java/org/jellyfin/androidtv/ui/home/carousel/CarouselItem.kt
 */
@Immutable
data class DuneCarouselItem(
    val item: BaseItem,
    val title: String,
    val description: String,
    val backdropUrl: String?,
    val logoUrl: String?,
    val runtimeTicks: Long?,
    val productionYear: Int?,
    val communityRating: Float?,
    val criticRating: Float?,
    val officialRating: String?,
) {
    val id: UUID get() = item.id

    companion object {
        /**
         * Image choice as DUNE (backdrop, falling back to the thumb image, logo of the item falling
         * back to the parent's logo), at smaller sizes than DUNE's 1920 x 1080: the backdrop panel is
         * 600 dp wide (about 1200 px on a 1080p TV), the logo box 214 dp.
         */
        fun from(
            dto: BaseItemDto,
            imageUrlService: ImageUrlService,
        ): DuneCarouselItem {
            val imageTags = dto.imageTags.orEmpty()
            val backdropTag = dto.backdropImageTags?.firstOrNull()
            val parentBackdropId = dto.parentBackdropItemId
            val parentBackdropTag = dto.parentBackdropImageTags?.firstOrNull()
            val thumbTag = imageTags[ImageType.THUMB]
            val backdropUrl =
                if (backdropTag != null) {
                    imageUrlService.getItemImageUrl(
                        itemId = dto.id,
                        imageType = ImageType.BACKDROP,
                        maxWidth = MAX_WIDTH,
                        maxHeight = MAX_HEIGHT,
                        tag = backdropTag,
                    )
                } else if (parentBackdropId != null && parentBackdropTag != null) {
                    imageUrlService.getItemImageUrl(
                        itemId = parentBackdropId,
                        imageType = ImageType.BACKDROP,
                        maxWidth = MAX_WIDTH,
                        maxHeight = MAX_HEIGHT,
                        tag = parentBackdropTag,
                    )
                } else if (thumbTag != null) {
                    imageUrlService.getItemImageUrl(
                        itemId = dto.id,
                        imageType = ImageType.THUMB,
                        fillWidth = MAX_WIDTH,
                        fillHeight = MAX_HEIGHT,
                        tag = thumbTag,
                    )
                } else {
                    null
                }
            val logoTag = imageTags[ImageType.LOGO]
            val parentLogoId = dto.parentLogoItemId
            val logoUrl =
                if (logoTag != null) {
                    imageUrlService.getItemImageUrl(
                        itemId = dto.id,
                        imageType = ImageType.LOGO,
                        maxWidth = LOGO_MAX_WIDTH,
                        tag = logoTag,
                    )
                } else if (parentLogoId != null && dto.parentLogoImageTag != null) {
                    imageUrlService.getItemImageUrl(
                        itemId = parentLogoId,
                        imageType = ImageType.LOGO,
                        maxWidth = LOGO_MAX_WIDTH,
                        tag = dto.parentLogoImageTag,
                    )
                } else {
                    null
                }
            return DuneCarouselItem(
                item = BaseItem(dto, false),
                title = dto.name.orEmpty(),
                description = dto.overview.orEmpty(),
                backdropUrl = backdropUrl,
                logoUrl = logoUrl,
                runtimeTicks = dto.runTimeTicks,
                productionYear = dto.productionYear,
                communityRating = dto.communityRating,
                criticRating = dto.criticRating,
                officialRating = dto.officialRating,
            )
        }

        private const val MAX_WIDTH = 1280
        private const val MAX_HEIGHT = 720

        /** Logos are drawn in a 214 x 98 dp box */
        private const val LOGO_MAX_WIDTH = 500
    }
}

private const val TICKS_PER_MINUTE = 600_000_000L

/**
 * Runtime as DUNE shows it: "2h 5m", "45m", or empty (CarouselItem.getRuntime)
 */
fun formatDuneRuntime(ticks: Long?): String {
    if (ticks == null) return ""
    val minutes = ticks / TICKS_PER_MINUTE
    val hours = minutes / 60
    val remainingMinutes = minutes % 60
    return when {
        hours > 0 -> "${hours}h ${remainingMinutes}m"
        minutes > 0 -> "${minutes}m"
        else -> ""
    }
}
