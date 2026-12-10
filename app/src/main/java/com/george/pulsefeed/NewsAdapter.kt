package com.george.pulsefeed

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class NewsAdapter(
    private val onClick: (NewsArticle) -> Unit,
    private val onLongClick: (NewsArticle) -> Unit
) : RecyclerView.Adapter<NewsAdapter.ArticleViewHolder>() {

    private val items = mutableListOf<NewsArticle>()

    fun submitList(newItems: List<NewsArticle>) {
        items.clear()
        items.addAll(newItems)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ArticleViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_article, parent, false)
        return ArticleViewHolder(view)
    }

    override fun onBindViewHolder(holder: ArticleViewHolder, position: Int) {
        val article = items[position]
        holder.bind(article)
        holder.itemView.setOnClickListener { onClick(article) }
        holder.itemView.setOnLongClickListener {
            onLongClick(article)
            true
        }
    }

    override fun getItemCount(): Int = items.size

    class ArticleViewHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val sourceText: TextView = view.findViewById(R.id.sourceText)
        private val dateText: TextView = view.findViewById(R.id.dateText)
        private val titleText: TextView = view.findViewById(R.id.titleText)
        private val summaryText: TextView = view.findViewById(R.id.summaryText)

        fun bind(article: NewsArticle) {
            sourceText.text = article.source
            dateText.text = article.pubDate
            titleText.text = article.title
            if (article.summary.isBlank() || article.summary == article.title) {
                summaryText.visibility = View.GONE
            } else {
                summaryText.visibility = View.VISIBLE
                summaryText.text = article.summary
            }
        }
    }
}
