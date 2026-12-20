package com.okhooni.daemoticon

data class StickerItem(
    val id: String,
    val packId: String,
    val label: String,
    val filePath: String,
    val mimeType: String,
    val isRemote: Boolean
) {
    val uniqueKey: String get() = "$packId/$id"
}

data class StickerPack(
    val id: String,
    val title: String,
    val isRemote: Boolean,
    val stickers: List<StickerItem>
)
