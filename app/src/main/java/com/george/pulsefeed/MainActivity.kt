package com.george.pulsefeed

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private val uiScope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var fetchJob: Job? = null

    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var recyclerView: RecyclerView
    private lateinit var errorView: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var adapter: NewsAdapter

    private var currentFeed: FeedSource = RssFetcher.feeds.first()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        swipeRefresh = findViewById(R.id.swipeRefresh)
        recyclerView = findViewById(R.id.recyclerView)
        errorView = findViewById(R.id.errorView)
        errorText = findViewById(R.id.errorText)
        val retryButton: MaterialButton = findViewById(R.id.retryButton)
        val chipGroup: ChipGroup = findViewById(R.id.categoryChipGroup)

        adapter = NewsAdapter(
            onClick = { article -> openArticle(article) },
            onLongClick = { article -> shareArticle(article) }
        )

        recyclerView.layoutManager = LinearLayoutManager(this)
        recyclerView.adapter = adapter

        RssFetcher.feeds.forEachIndexed { index, feed ->
            val chip = Chip(this).apply {
                id = View.generateViewId()
                text = feed.label
                isCheckable = true
                isChecked = index == 0
                setOnClickListener {
                    if (currentFeed != feed) {
                        currentFeed = feed
                        loadFeed()
                    }
                }
            }
            chipGroup.addView(chip)
        }

        swipeRefresh.setOnRefreshListener { loadFeed() }
        retryButton.setOnClickListener { loadFeed() }

        loadFeed()
    }

    private fun loadFeed() {
        fetchJob?.cancel()
        errorView.visibility = View.GONE
        swipeRefresh.isRefreshing = true

        val targetFeed = currentFeed
        fetchJob = uiScope.launch {
            try {
                val articles = withContext(Dispatchers.IO) {
                    RssFetcher.fetch(targetFeed)
                }
                swipeRefresh.isRefreshing = false
                if (articles.isEmpty()) {
                    showError("No stories found in ${targetFeed.sourceName}.")
                } else {
                    adapter.submitList(articles)
                    recyclerView.scrollToPosition(0)
                }
            } catch (e: Exception) {
                swipeRefresh.isRefreshing = false
                showError("Couldn't load ${targetFeed.sourceName}.\n${e.localizedMessage ?: "Check your connection."}")
            }
        }
    }

    private fun showError(message: String) {
        errorText.text = message
        errorView.visibility = View.VISIBLE
    }

    private fun openArticle(article: NewsArticle) {
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(article.link))
            startActivity(intent)
        } catch (_: Exception) {
            Toast.makeText(this, "No browser app found to open link", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareArticle(article: NewsArticle) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, article.title)
            putExtra(Intent.EXTRA_TEXT, "${article.title}\n${article.link}")
        }
        startActivity(Intent.createChooser(shareIntent, "Share article"))
    }

    override fun onDestroy() {
        super.onDestroy()
        uiScope.cancel()
    }
}
