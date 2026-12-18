package com.george.pulsefeed.signals

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.george.pulsefeed.R
import com.google.android.material.card.MaterialCardView

class SignalsAdapter(
    private val onClick: (SignalArticle) -> Unit,
    private val onLongClick: (SignalArticle) -> Unit
) : ListAdapter<SignalArticle, SignalsAdapter.ArticleViewHolder>(DIFF) {

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<SignalArticle>() {
            override fun areItemsTheSame(a: SignalArticle, b: SignalArticle) = a.link == b.link
            override fun areContentsTheSame(a: SignalArticle, b: SignalArticle) = a == b
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ArticleViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_article, parent, false)
        return ArticleViewHolder(view)
    }

    override fun onBindViewHolder(holder: ArticleViewHolder, position: Int) {
        val article = getItem(position)
        holder.bind(article)
        holder.itemView.setOnClickListener { onClick(article) }
        holder.itemView.setOnLongClickListener {
            onLongClick(article)
            true
        }
    }

    class ArticleViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val card: MaterialCardView = view.findViewById(R.id.articleCard)
        private val sourceText: TextView = view.findViewById(R.id.sourceText)
        private val dateText: TextView = view.findViewById(R.id.dateText)
        private val signalBadge: TextView = view.findViewById(R.id.signalBadge)
        private val titleText: TextView = view.findViewById(R.id.titleText)
        private val summaryText: TextView = view.findViewById(R.id.summaryText)

        fun bind(article: SignalArticle) {
            val ctx = itemView.context
            sourceText.text = article.source.uppercase()
            dateText.text = article.pubDate
            titleText.text = article.title

            if (article.signalScore > 0 && article.matchedTags.isNotEmpty()) {
                signalBadge.visibility = View.VISIBLE
                signalBadge.text = "⚡ ${article.matchedTags.joinToString(" · ")}"
                card.strokeColor = ContextCompat.getColor(ctx, R.color.accent_amber)
            } else {
                signalBadge.visibility = View.GONE
                card.strokeColor = ContextCompat.getColor(ctx, R.color.border_hairline)
            }

            if (article.summary.isBlank() || article.summary == article.title) {
                summaryText.visibility = View.GONE
            } else {
                summaryText.visibility = View.VISIBLE
                summaryText.text = article.summary
            }
        }
    }
}
