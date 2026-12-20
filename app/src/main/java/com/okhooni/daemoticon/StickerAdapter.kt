package com.okhooni.daemoticon

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import androidx.recyclerview.widget.RecyclerView

class StickerAdapter(
    private val onStickerClick: (StickerItem) -> Unit
) : RecyclerView.Adapter<StickerAdapter.StickerViewHolder>() {

    private var items: List<StickerItem> = emptyList()

    fun submitList(newItems: List<StickerItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): StickerViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_sticker, parent, false)
        return StickerViewHolder(view)
    }

    override fun onBindViewHolder(holder: StickerViewHolder, position: Int) {
        val item = items[position]
        holder.bind(item, onStickerClick)
    }

    override fun getItemCount(): Int = items.size

    class StickerViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivSticker: ImageView = itemView.findViewById(R.id.ivSticker)

        fun bind(item: StickerItem, onClick: (StickerItem) -> Unit) {
            ivSticker.contentDescription = item.label
            StickerBitmapCache.loadInto(itemView.context, item, ivSticker)
            itemView.setOnClickListener { onClick(item) }
        }
    }
}
