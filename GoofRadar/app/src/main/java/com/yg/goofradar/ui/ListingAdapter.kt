package com.yg.goofradar.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.yg.goofradar.R
import com.yg.goofradar.core.Notify
import com.yg.goofradar.model.Listing

class ListingAdapter(
    private val onClick: (Listing) -> Unit,
    private val onLongClick: (Listing) -> Unit
) : RecyclerView.Adapter<ListingAdapter.VH>() {

    private val data = ArrayList<Listing>()

    fun submit(list: List<Listing>) {
        data.clear()
        data.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_listing, parent, false)
        return VH(v)
    }

    override fun getItemCount(): Int = data.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        holder.bind(data[position])
    }

    inner class VH(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val ivPic: ImageView = itemView.findViewById(R.id.ivPic)
        private val tvTitle: TextView = itemView.findViewById(R.id.tvTitle)
        private val tvTitleCn: TextView = itemView.findViewById(R.id.tvTitleCn)
        private val tvPrice: TextView = itemView.findViewById(R.id.tvPrice)
        private val tvMeta: TextView = itemView.findViewById(R.id.tvMeta)
        private val tvTags: TextView = itemView.findViewById(R.id.tvTags)

        fun bind(l: Listing) {
            tvTitle.text = l.title
            tvPrice.text = l.priceText()

            val cn = l.titleCn
            if (!cn.isNullOrBlank()) {
                tvTitleCn.visibility = View.VISIBLE
                tvTitleCn.text = cn
            } else {
                tvTitleCn.visibility = View.GONE
            }

            val meta = buildString {
                append(l.platform.label)
                l.region?.let { if (it.isNotBlank()) append(" · ").append(it) }
                l.seller?.let { if (it.isNotBlank()) append(" · ").append(it) }
                append(" · ").append(Notify.fmtTime(l.foundAt))
            }
            tvMeta.text = meta

            val tags = buildString {
                if (l.isAuction) {
                    append("拍卖")
                    if (l.endTime > 0) append(" · ").append(Notify.fmtLeft(l.endTime)).append("后结束")
                }
                if (l.keywordsHit.isNotEmpty()) {
                    if (isNotEmpty()) append("  ")
                    append("命中：").append(l.keywordsHit.joinToString("/"))
                }
            }
            if (tags.isBlank()) {
                tvTags.visibility = View.GONE
            } else {
                tvTags.visibility = View.VISIBLE
                tvTags.text = tags
            }

            val img = l.imageUrl
            if (!img.isNullOrBlank()) {
                Glide.with(itemView.context)
                    .load(img)
                    .centerCrop()
                    .into(ivPic)
            } else {
                Glide.with(itemView.context).clear(ivPic)
            }

            itemView.setOnClickListener { onClick(l) }
            itemView.setOnLongClickListener {
                onLongClick(l)
                true
            }
        }
    }
}
