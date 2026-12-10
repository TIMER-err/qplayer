package dev.t1m3.qplayer.app

import dev.t1m3.qplayer.app.bridge.AlbumItem
import dev.t1m3.qplayer.app.bridge.ArtistItem
import dev.t1m3.qplayer.app.bridge.ArtistRef
import dev.t1m3.qplayer.app.bridge.HomeSection
import dev.t1m3.qplayer.app.bridge.LoginMethod
import dev.t1m3.qplayer.app.bridge.LyricRow
import dev.t1m3.qplayer.app.bridge.PlaylistItem
import dev.t1m3.qplayer.app.bridge.PlaylistSubscription
import dev.t1m3.qplayer.app.bridge.PluginCatalogEntry
import dev.t1m3.qplayer.app.bridge.PluginRow
import dev.t1m3.qplayer.app.bridge.PluginUiContributionRow
import dev.t1m3.qplayer.app.bridge.SettingGroup
import dev.t1m3.qplayer.app.bridge.SettingSpec
import dev.t1m3.qplayer.app.bridge.SettingValue
import dev.t1m3.qplayer.app.bridge.SongCommentItem
import dev.t1m3.qplayer.app.bridge.SongItem
import dev.t1m3.qplayer.app.bridge.SourceAccountRow
import dev.t1m3.qplayer.bridge.SearchRow
import dev.t1m3.qplayer.lyric.LyricLine
import dev.t1m3.qplayer.media.Album
import dev.t1m3.qplayer.media.Artist
import dev.t1m3.qplayer.media.Playlist
import dev.t1m3.qplayer.media.Song
import dev.t1m3.qplayer.media.SongComment
import dev.t1m3.qplayer.model.Track
import dev.t1m3.qplayer.netease.dto.NeteaseAlbum
import dev.t1m3.qplayer.netease.dto.NeteaseArtist
import dev.t1m3.qplayer.netease.dto.NeteasePlaylist
import dev.t1m3.qplayer.netease.dto.NeteaseSong
import dev.t1m3.qplayer.media.HomeSection as CoreHomeSection
import dev.t1m3.qplayer.media.LoginMethod as CoreLoginMethod
import dev.t1m3.qplayer.playlist.PlaylistSubscription as CorePlaylistSubscription
import dev.t1m3.qplayer.plugin.PluginCatalogEntry as CorePluginCatalogEntry
import dev.t1m3.qplayer.plugin.PluginRow as CorePluginRow
import dev.t1m3.qplayer.plugin.PluginUiContributionRow as CorePluginUiContributionRow
import dev.t1m3.qplayer.plugin.SourceAccountRow as CoreSourceAccountRow
import dev.t1m3.qplayer.settings.SettingGroup as CoreSettingGroup
import dev.t1m3.qplayer.settings.SettingSpec as CoreSettingSpec

/*
 * Core POJO → bridge item conversions (field mapping in ui-bridge-contract.md, "Items").
 * Java strings may be null; every one arrives as "".
 */

/**
 * Remaps a core list only when the core replaces it. The core never mutates a published
 * list in place, so identity tells whether anything changed. Owner thread only.
 */
internal class ListMapper<S : Any, T : Any>(private val transform: (S) -> T) {
    private var source: List<S?>? = null
    private var mapped: List<T> = emptyList()

    fun map(list: List<S?>?): List<T> {
        val current = list ?: emptyList()
        if (current !== source) {
            source = current
            mapped = current.mapNotNull { it?.let(transform) }
        }
        return mapped
    }
}

private fun idText(id: Long): String = if (id != 0L) id.toString() else ""

internal fun Track.toSongItem(): SongItem {
    val media = mediaId.orEmpty()
    val path = filePath.orEmpty()
    return SongItem(
        key = media.ifEmpty { path },
        mediaId = media,
        songId = neteaseId,
        filePath = path,
        customId = customId.orEmpty(),
        title = title.orEmpty(),
        artist = artist.orEmpty(),
        artistId = artistId,
        artistMediaId = artistMediaId.orEmpty(),
        artistIdsCsv = artistIdsCsv.orEmpty(),
        artistNamesCsv = artistNamesCsv.orEmpty(),
        album = album.orEmpty(),
        durationMs = durationMs,
        coverUrl = coverUrl.orEmpty(),
        coverThumbPath = coverThumbPath.orEmpty(),
        trial = trial,
    )
}

internal fun NeteaseSong.toSongItem(): SongItem = SongItem(
    key = id.toString(),
    songId = id,
    title = name.orEmpty(),
    artist = artist.orEmpty(),
    artistId = artistId,
    artistIdsCsv = artistIdsCsv.orEmpty(),
    artistNamesCsv = artistNamesCsv.orEmpty(),
    album = album.orEmpty(),
    albumId = idText(albumId),
    durationMs = durationMs,
    coverUrl = coverUrl.orEmpty(),
    coverThumbPath = coverThumbPath.orEmpty(),
    cachedOffline = cachedOffline,
    fee = fee,
)

internal fun Song.toSongItem(): SongItem {
    val media = id.orEmpty()
    return SongItem(
        key = media,
        mediaId = media,
        title = name.orEmpty().ifEmpty { title.orEmpty() },
        artist = artist.orEmpty(),
        artistMediaId = artistMediaId.orEmpty(),
        artistIdsCsv = artistIdsCsv.orEmpty(),
        artistNamesCsv = artistNamesCsv.orEmpty(),
        album = album?.name.orEmpty(),
        albumId = album?.id.orEmpty(),
        durationMs = durationMs,
        coverUrl = coverUrl.orEmpty().ifEmpty { artworkUrl.orEmpty() },
        coverThumbPath = coverThumbPath.orEmpty(),
        cachedOffline = cachedOffline,
        trial = trial,
        playable = playable,
        restricted = restricted,
    )
}

/** Key follows VirtualSongList's rowId: mediaId, else the numeric id as text (never empty). */
internal fun SearchRow.toSongItem(): SongItem {
    val media = mediaId.orEmpty()
    return SongItem(
        key = media.ifEmpty { id.toString() },
        mediaId = media,
        songId = id,
        filePath = filePath.orEmpty(),
        customId = customId.orEmpty(),
        title = name.orEmpty(),
        artist = artist.orEmpty(),
        artistId = artistId,
        artistMediaId = artistMediaId.orEmpty(),
        artistIdsCsv = artistIdsCsv.orEmpty(),
        artistNamesCsv = artistNamesCsv.orEmpty(),
        coverThumbPath = coverThumbPath.orEmpty(),
        searchKind = kind.orEmpty(),
        kindLabel = kindLabel.orEmpty(),
        providerId = providerId.orEmpty(),
        menuEnabled = menuEnabled,
    )
}

internal fun Playlist.toItem(): PlaylistItem = PlaylistItem(
    id = id.orEmpty(),
    name = name.orEmpty(),
    description = description.orEmpty(),
    coverUrl = coverUrl.orEmpty().ifEmpty { artworkUrl.orEmpty() },
    coverThumbPath = coverThumbPath.orEmpty(),
    artworkUrl = artworkUrl.orEmpty(),
    sourceName = sourceName.orEmpty(),
    ownerId = owner?.id.orEmpty(),
    ownerName = owner?.name.orEmpty(),
    trackCount = trackCount,
    playCount = playCount,
    subscribed = subscribed,
    owned = owned,
    mutable = mutable,
    deletable = deletable,
)

internal fun NeteasePlaylist.toItem(): PlaylistItem = PlaylistItem(
    id = id.toString(),
    name = name.orEmpty(),
    description = description.orEmpty(),
    coverUrl = coverUrl.orEmpty(),
    coverThumbPath = coverThumbPath.orEmpty(),
    ownerId = idText(creatorUid),
    ownerName = creatorNickname.orEmpty(),
    trackCount = trackCount.toLong(),
    playCount = playCount,
    subscribed = subscribed,
    owned = owned,
)

internal fun Album.toItem(): AlbumItem = AlbumItem(
    id = id.orEmpty(),
    name = name.orEmpty(),
    coverUrl = coverUrl.orEmpty().ifEmpty { artworkUrl.orEmpty() },
    coverThumbPath = coverThumbPath.orEmpty(),
    artistName = artistName.orEmpty(),
    artistId = artistMediaId.orEmpty(),
    publishTimeMs = publishTimeMs,
    description = description.orEmpty(),
    trackCount = trackCount,
)

internal fun NeteaseAlbum.toItem(): AlbumItem = AlbumItem(
    id = id.toString(),
    name = name.orEmpty(),
    coverUrl = coverUrl.orEmpty(),
    coverThumbPath = coverThumbPath.orEmpty(),
    artistName = artistName.orEmpty(),
    artistId = idText(artistId),
    publishTimeMs = publishTime,
    description = description.orEmpty(),
    trackCount = trackCount,
)

internal fun Artist.toItem(): ArtistItem = ArtistItem(
    id = id.orEmpty(),
    name = name.orEmpty(),
    coverUrl = coverUrl.orEmpty().ifEmpty { artworkUrl.orEmpty() },
    coverThumbPath = coverThumbPath.orEmpty(),
    description = description.orEmpty(),
    albumCount = albumCount,
    songCount = songCount,
)

internal fun NeteaseArtist.toItem(): ArtistItem = ArtistItem(
    id = id.toString(),
    name = name.orEmpty(),
    coverUrl = coverUrl.orEmpty(),
    coverThumbPath = coverThumbPath.orEmpty(),
    description = briefDesc.orEmpty(),
    albumCount = albumSize,
    songCount = musicSize,
)

internal fun NeteaseSong.ArtistRef.toItem(): ArtistRef = ArtistRef(
    id = id,
    mediaId = mediaId.orEmpty(),
    name = name.orEmpty(),
    coverUrl = coverUrl.orEmpty(),
    coverThumbPath = coverThumbPath.orEmpty(),
)

internal fun CoreHomeSection.toItem(): HomeSection = HomeSection(
    title = title.orEmpty(),
    start = start,
    count = count,
)

internal fun CorePluginRow.toItem(): PluginRow = PluginRow(
    id = id.orEmpty(),
    name = name.orEmpty(),
    version = version.orEmpty(),
    enabled = enabled,
    primary = primary,
    signed = signed,
    permissions = permissions.orEmpty(),
)

internal fun CoreSourceAccountRow.toItem(): SourceAccountRow = SourceAccountRow(
    providerId = providerId.orEmpty(),
    sourceName = sourceName.orEmpty(),
    primary = primary,
    loggedIn = loggedIn,
    accountError = accountError,
    canCreatePlaylist = canCreatePlaylist,
    displayName = displayName.orEmpty(),
    avatarUrl = avatarUrl.orEmpty(),
    membershipTier = membershipTier,
    level = level,
    signature = signature.orEmpty(),
)

internal fun CorePluginCatalogEntry.toItem(): PluginCatalogEntry = PluginCatalogEntry(
    id = id.orEmpty(),
    name = name.orEmpty(),
    description = description.orEmpty(),
    version = version.orEmpty(),
    minHostVersion = minHostVersion.orEmpty(),
    homepage = homepage.orEmpty(),
    downloadUrl = downloadUrl.orEmpty(),
    publisherKey = publisherKey.orEmpty(),
    installed = installed,
    installedVersion = installedVersion.orEmpty(),
    updateAvailable = updateAvailable,
)

internal fun CorePluginUiContributionRow.toItem(): PluginUiContributionRow = PluginUiContributionRow(
    pluginId = pluginId.orEmpty(),
    pluginName = pluginName.orEmpty(),
    id = id.orEmpty(),
    placement = placement.orEmpty(),
    label = label.orEmpty(),
    icon = icon.orEmpty().ifEmpty { "extension" },
)

internal fun CorePlaylistSubscription.toItem(): PlaylistSubscription = PlaylistSubscription(
    sourcePlaylistId = sourcePlaylistId.orEmpty(),
    provider = provider.orEmpty(),
    name = name.orEmpty(),
    providerName = providerName.orEmpty(),
    artworkUrl = artworkUrl.orEmpty(),
    lastSyncedAtMs = lastSyncedAtMs,
    trackCount = trackCount,
    lastError = lastError.orEmpty(),
)

internal fun CoreLoginMethod.toItem(): LoginMethod = LoginMethod(
    id = id.orEmpty(),
    type = type.orEmpty(),
    label = label.orEmpty(),
    instructions = instructions.orEmpty(),
    webUrl = webUrl.orEmpty(),
    cookieUrl = cookieUrl.orEmpty(),
    credentialCookieName = credentialCookieName.orEmpty(),
    appLabel = appLabel.orEmpty(),
)

internal fun LyricLine.toRow(): LyricRow = LyricRow(
    startMs = startMs(),
    text = text().orEmpty(),
    translation = translation.orEmpty(),
)

internal fun SongComment.toItem(): SongCommentItem = SongCommentItem(
    id = id.orEmpty(),
    author = author.orEmpty(),
    avatarUrl = avatarUrl.orEmpty(),
    content = content.orEmpty(),
    timeText = timeText.orEmpty(),
    likeCount = likeCount,
    liked = liked,
    ipLocation = ipLocation.orEmpty(),
    replyToAuthor = replyToAuthor.orEmpty(),
    replyToContent = replyToContent.orEmpty(),
    replyCount = replyCount,
    replies = replies.orEmpty().map { it.toItem() },
    images = images.orEmpty().toList(),
)

/** A SettingsCore value (Boolean / Integer / String) as a [SettingValue]; null for anything else. */
internal fun settingValueOf(raw: Any?): SettingValue? = when (raw) {
    is Boolean -> SettingValue.Bool(raw)
    is Number -> SettingValue.Integer(raw.toInt())
    is String -> SettingValue.Text(raw)
    else -> null
}

internal fun CoreSettingGroup.toItem(): SettingGroup = SettingGroup(
    id = id.orEmpty(),
    rows = rows.orEmpty().mapNotNull { it?.toItem() },
)

internal fun CoreSettingSpec.toItem(): SettingSpec = SettingSpec(
    key = key.orEmpty(),
    type = type.orEmpty(),
    category = category.orEmpty(),
    group = group.orEmpty(),
    title = title.orEmpty(),
    desc = desc.orEmpty(),
    def = settingValueOf(def),
    min = min,
    max = max,
    step = step,
    scale = scale,
    unit = unit.orEmpty(),
    dots = dots,
    options = options.orEmpty().map { it.orEmpty() },
    hint = hint.orEmpty(),
    button = button.orEmpty(),
    action = action.orEmpty(),
    provider = provider.orEmpty(),
    dependsOn = dependsOn.orEmpty(),
    platform = platform.orEmpty(),
    icon = icon.orEmpty(),
    buttonType = buttonType.orEmpty(),
    inlineProvider = inlineProvider,
    accessory = accessory.orEmpty(),
    hidden = hidden,
)
