package com.george.pulsefeed.signals

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.ContextCompat
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import com.george.pulsefeed.R
import com.google.android.material.button.MaterialButton
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SignalsFragment : Fragment() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var fetchJob: Job? = null

    private lateinit var chipGroup: ChipGroup
    private lateinit var btnSignalBoost: TextView
    private lateinit var btnAddFeed: TextView
    private lateinit var swipeRefresh: SwipeRefreshLayout
    private lateinit var recyclerView: RecyclerView
    private lateinit var errorView: LinearLayout
    private lateinit var errorText: TextView
    private lateinit var adapter: SignalsAdapter

    private var currentSource: SignalSource? = null
    private var viewingSaved = false
    private var signalBoostSort = false
    private var rawArticles: List<SignalArticle> = emptyList()

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_signals, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        chipGroup = view.findViewById(R.id.signalsChipGroup)
        btnSignalBoost = view.findViewById(R.id.btnSignalBoost)
        btnAddFeed = view.findViewById(R.id.btnAddFeed)
        swipeRefresh = view.findViewById(R.id.signalsSwipeRefresh)
        recyclerView = view.findViewById(R.id.signalsRecycler)
        errorView = view.findViewById(R.id.signalsErrorView)
        errorText = view.findViewById(R.id.signalsErrorText)
        val retryBtn: MaterialButton = view.findViewById(R.id.signalsRetryBtn)

        adapter = SignalsAdapter(
            onClick = { article -> showReaderDialog(article) },
            onLongClick = { article -> shareArticle(article) }
        )

        recyclerView.layoutManager = LinearLayoutManager(requireContext())
        recyclerView.adapter = adapter

        swipeRefresh.setColorSchemeColors(ContextCompat.getColor(requireContext(), R.color.accent_cyan))
        swipeRefresh.setProgressBackgroundColorSchemeColor(
            ContextCompat.getColor(requireContext(), R.color.bg_surface_elevated)
        )
        swipeRefresh.setOnRefreshListener { loadCurrent() }
        retryBtn.setOnClickListener { loadCurrent() }

        btnSignalBoost.setOnClickListener {
            signalBoostSort = !signalBoostSort
            updateBoostButtonStyle()
            applyListTransform()
            Toast.makeText(
                requireContext(),
                if (signalBoostSort) "⚡ Sorting high-signal AI & Energy items first" else "Chronological order",
                Toast.LENGTH_SHORT
            ).show()
        }

        btnAddFeed.setOnClickListener { showAddFeedDialog() }

        rebuildChips()
        loadCurrent()
    }

    private fun updateBoostButtonStyle() {
        val ctx = requireContext()
        if (signalBoostSort) {
            btnSignalBoost.setBackgroundResource(R.drawable.bg_pill_amber)
            btnSignalBoost.setTextColor(ContextCompat.getColor(ctx, R.color.accent_amber))
        } else {
            btnSignalBoost.setBackgroundResource(R.drawable.bg_surface_pill)
            btnSignalBoost.setTextColor(ContextCompat.getColor(ctx, R.color.text_secondary))
        }
    }

    private fun rebuildChips() {
        val ctx = requireContext()
        chipGroup.removeAllViews()
        val feeds = SignalsFetcher.getAllFeeds(ctx)
        if (currentSource == null && !viewingSaved) {
            currentSource = feeds.first()
        }

        feeds.forEach { feed ->
            val chip = Chip(ctx, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                text = feed.label
                isCheckable = true
                isChecked = !viewingSaved && currentSource?.id == feed.id
                setChipBackgroundColorResource(R.color.chip_bg_selector)
                setChipStrokeColorResource(R.color.chip_stroke_selector)
                chipStrokeWidth = resources.displayMetrics.density
                setTextColor(ContextCompat.getColorStateList(ctx, R.color.chip_text_selector))
                isCheckedIconVisible = false
                setOnClickListener {
                    viewingSaved = false
                    if (currentSource?.id != feed.id) {
                        currentSource = feed
                        loadCurrent()
                    }
                }
            }
            chipGroup.addView(chip)
        }

        val savedChip = Chip(ctx, null, com.google.android.material.R.attr.chipStyle).apply {
            id = View.generateViewId()
            text = "★ Saved"
            isCheckable = true
            isChecked = viewingSaved
            setChipBackgroundColorResource(R.color.chip_bg_selector)
            setChipStrokeColorResource(R.color.chip_stroke_selector)
            chipStrokeWidth = resources.displayMetrics.density
            setTextColor(ContextCompat.getColorStateList(ctx, R.color.chip_text_selector))
            isCheckedIconVisible = false
            setOnClickListener {
                viewingSaved = true
                loadCurrent()
            }
        }
        chipGroup.addView(savedChip)
    }

    private fun loadCurrent() {
        fetchJob?.cancel()
        errorView.visibility = View.GONE

        if (viewingSaved) {
            swipeRefresh.isRefreshing = false
            rawArticles = SignalsFetcher.getBookmarks(requireContext())
            if (rawArticles.isEmpty()) {
                adapter.submitList(emptyList())
                showError("No saved signals yet.\nTap any item to bookmark it for offline reading.")
            } else {
                applyListTransform()
            }
            return
        }

        val source = currentSource ?: return
        swipeRefresh.isRefreshing = true
        fetchJob = scope.launch {
            try {
                val articles = withContext(Dispatchers.IO) { SignalsFetcher.fetch(source) }
                rawArticles = articles
                if (articles.isEmpty()) {
                    adapter.submitList(emptyList())
                    showError("No items parsed from ${source.sourceName}.")
                } else {
                    applyListTransform()
                    recyclerView.scrollToPosition(0)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                showError("Could not load ${source.sourceName}.\n${e.localizedMessage ?: "Check connection."}")
            } finally {
                swipeRefresh.isRefreshing = false
            }
        }
    }

    private fun applyListTransform() {
        val list = if (signalBoostSort) {
            rawArticles.sortedByDescending { it.signalScore }
        } else {
            rawArticles
        }
        adapter.submitList(list)
    }

    private fun showError(msg: String) {
        errorText.text = msg
        errorView.visibility = View.VISIBLE
    }

    private fun showReaderDialog(article: SignalArticle) {
        val ctx = requireContext()
        val saved = SignalsFetcher.isBookmarked(ctx, article.link)
        val body = buildString {
            append("${article.source.uppercase()}")
            if (article.pubDate.isNotBlank()) append(" • ${article.pubDate}")
            if (article.matchedTags.isNotEmpty()) append("\n⚡ ${article.matchedTags.joinToString(" · ")}")
            append("\n\n")
            append(if (article.summary.isNotBlank()) article.summary else "No preview summary available. Open the full link below.")
        }

        AlertDialog.Builder(ctx)
            .setTitle(article.title)
            .setMessage(body)
            .setPositiveButton("OPEN LINK") { _, _ -> openLink(article.link) }
            .setNeutralButton(if (saved) "REMOVE ★" else "SAVE ★") { _, _ ->
                val nowSaved = SignalsFetcher.toggleBookmark(ctx, article)
                Toast.makeText(ctx, if (nowSaved) "Saved to ★ Signals" else "Removed from Saved", Toast.LENGTH_SHORT).show()
                if (viewingSaved) loadCurrent()
            }
            .setNegativeButton("SHARE") { _, _ -> shareArticle(article) }
            .show()
    }

    private fun showAddFeedDialog() {
        val ctx = requireContext()
        val container = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(48, 24, 48, 8)
        }
        val nameInput = EditText(ctx).apply { hint = "Feed name (e.g. CleanTechnica)" }
        val urlInput = EditText(ctx).apply { hint = "RSS or Atom URL (https://...)" }
        container.addView(nameInput)
        container.addView(urlInput)

        AlertDialog.Builder(ctx)
            .setTitle("Add Custom RSS / Atom Feed")
            .setView(container)
            .setPositiveButton("ADD") { _, _ ->
                val name = nameInput.text.toString().trim()
                val url = urlInput.text.toString().trim()
                if (name.isNotBlank() && url.startsWith("http")) {
                    SignalsFetcher.addCustomFeed(ctx, name, url)
                    viewingSaved = false
                    currentSource = SignalsFetcher.getAllFeeds(ctx).last()
                    rebuildChips()
                    loadCurrent()
                } else {
                    Toast.makeText(ctx, "Enter a name and valid https:// URL", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("CANCEL", null)
            .show()
    }

    private fun openLink(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
        } catch (_: Exception) {
            Toast.makeText(requireContext(), "No browser app found", Toast.LENGTH_SHORT).show()
        }
    }

    private fun shareArticle(article: SignalArticle) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, article.title)
            putExtra(Intent.EXTRA_TEXT, "${article.title}\n${article.link}")
        }
        startActivity(Intent.createChooser(shareIntent, "Share signal"))
    }

    override fun onDestroyView() {
        super.onDestroyView()
        scope.cancel()
    }
}
