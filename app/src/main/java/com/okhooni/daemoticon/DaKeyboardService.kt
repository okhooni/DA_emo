package com.okhooni.daemoticon

import android.content.ClipDescription
import android.content.Context
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.view.inputmethod.EditorInfoCompat
import androidx.core.view.inputmethod.InputConnectionCompat
import androidx.core.view.inputmethod.InputContentInfoCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import java.util.concurrent.Executors

class DaKeyboardService : InputMethodService() {

    private lateinit var repository: StickerRepository
    private lateinit var adapter: StickerAdapter
    private var tabContainer: LinearLayout? = null
    private var recyclerStickers: RecyclerView? = null
    private var tvEmptyState: TextView? = null

    private var allPacks: List<StickerPack> = emptyList()
    private var selectedTabId: String = TAB_AEGYO_DEFAULT

    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        repository = StickerRepository(this)
    }

    override fun onCreateInputView(): View {
        val view = layoutInflater.inflate(R.layout.keyboard_view, null)
        tabContainer = view.findViewById(R.id.tabContainer)
        recyclerStickers = view.findViewById(R.id.recyclerStickers)
        tvEmptyState = view.findViewById(R.id.tvEmptyState)

        val btnSwitch = view.findViewById<ImageButton>(R.id.btnSwitchKeyboard)
        btnSwitch.setOnClickListener { switchBackToPreviousKeyboard() }
        btnSwitch.setOnLongClickListener {
            showKeyboardPicker()
            true
        }

        val btnSync = view.findViewById<ImageButton>(R.id.btnSyncPacks)
        btnSync.setOnClickListener { triggerQuickSync() }

        adapter = StickerAdapter { sticker -> sendSticker(sticker) }
        val spanCount = computeSpanCount()
        recyclerStickers?.layoutManager = GridLayoutManager(this, spanCount)
        recyclerStickers?.adapter = adapter

        reloadPacksAndRender()
        return view
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        // Re-check span count in case Fold screen was opened or closed
        val rv = recyclerStickers
        val lm = rv?.layoutManager as? GridLayoutManager
        val targetSpan = computeSpanCount()
        if (lm != null && lm.spanCount != targetSpan) {
            lm.spanCount = targetSpan
        }
        reloadPacksAndRender()
    }

    private fun computeSpanCount(): Int {
        val widthDp = resources.configuration.screenWidthDp
        return when {
            widthDp >= 600 -> 6 // Unfolded foldable or tablet
            widthDp >= 380 -> 4 // Standard Android phone
            else -> 3           // Narrow cover screen
        }
    }

    private fun reloadPacksAndRender() {
        allPacks = repository.loadAllPacks()
        if (selectedTabId != TAB_RECENT && allPacks.none { it.id == selectedTabId }) {
            selectedTabId = allPacks.firstOrNull()?.id ?: TAB_RECENT
        }
        renderTabs()
        renderStickersForSelectedTab()
    }

    private fun renderTabs() {
        val container = tabContainer ?: return
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)

        val tabs = mutableListOf<Pair<String, String>>()
        tabs.add(Pair(TAB_RECENT, getString(R.string.tab_recent)))
        for (pack in allPacks) {
            tabs.add(Pair(pack.id, pack.title))
        }

        for ((tabId, title) in tabs) {
            val tv = inflater.inflate(R.layout.item_tab, container, false) as TextView
            tv.text = title
            val isSelected = (tabId == selectedTabId)
            tv.setBackgroundResource(
                if (isSelected) R.drawable.bg_tab_selected else R.drawable.bg_tab_unselected
            )
            tv.setTextColor(
                ContextCompat.getColor(
                    this,
                    if (isSelected) android.R.color.white else R.color.da_text_primary
                )
            )
            tv.setOnClickListener {
                selectedTabId = tabId
                renderTabs()
                renderStickersForSelectedTab()
            }
            container.addView(tv)
        }
    }

    private fun renderStickersForSelectedTab() {
        val list = if (selectedTabId == TAB_RECENT) {
            repository.getRecentStickers(allPacks)
        } else {
            allPacks.firstOrNull { it.id == selectedTabId }?.stickers ?: emptyList()
        }
        adapter.submitList(list)
        tvEmptyState?.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun sendSticker(item: StickerItem) {
        val ic = currentInputConnection
        val editorInfo = currentInputEditorInfo
        if (ic == null || editorInfo == null) {
            Toast.makeText(this, "입력창을 먼저 선택해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }

        ioExecutor.execute {
            try {
                val file = repository.ensureShareableFile(item)
                val authority = "${packageName}.stickerprovider"
                val contentUri = FileProvider.getUriForFile(this, authority, file)

                val supportedMimes = EditorInfoCompat.getContentMimeTypes(editorInfo)
                val isSupported = supportedMimes.any { pattern ->
                    ClipDescription.compareMimeTypes(item.mimeType, pattern)
                }

                if (isSupported) {
                    // Explicitly grant read permission to target app (important for KakaoTalk on Android 11+)
                    val targetPkg = editorInfo.packageName
                    if (!targetPkg.isNullOrBlank()) {
                        try {
                            grantUriPermission(
                                targetPkg,
                                contentUri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION
                            )
                        } catch (_: Exception) {
                        }
                    }

                    val description = ClipDescription(item.label, arrayOf(item.mimeType))
                    val inputContentInfo = InputContentInfoCompat(contentUri, description, null)
                    val flags = InputConnectionCompat.INPUT_CONTENT_GRANT_READ_URI_PERMISSION

                    mainHandler.post {
                        val committed = InputConnectionCompat.commitContent(
                            ic,
                            editorInfo,
                            inputContentInfo,
                            flags,
                            null
                        )
                        if (committed) {
                            repository.recordRecent(item)
                            if (selectedTabId == TAB_RECENT) {
                                renderStickersForSelectedTab()
                            }
                        } else {
                            fallbackShare(contentUri, item.mimeType)
                        }
                    }
                } else {
                    mainHandler.post {
                        fallbackShare(contentUri, item.mimeType)
                    }
                }
            } catch (e: Exception) {
                mainHandler.post {
                    Toast.makeText(this, "전송 오류: ${e.message}", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    private fun fallbackShare(contentUri: android.net.Uri, mimeType: String) {
        try {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mimeType
                putExtra(Intent.EXTRA_STREAM, contentUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            val chooser = Intent.createChooser(intent, "이모티콘 공유").apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            startActivity(chooser)
        } catch (_: Exception) {
            Toast.makeText(this, "이 입력창은 이미지 직접 전송을 지원하지 않습니다.", Toast.LENGTH_SHORT).show()
        }
    }

    private fun switchBackToPreviousKeyboard() {
        val switched = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            switchToPreviousInputMethod()
        } else {
            @Suppress("DEPRECATION")
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val token = window?.window?.attributes?.token
            if (token != null) {
                @Suppress("DEPRECATION")
                imm.switchToLastInputMethod(token)
            } else {
                false
            }
        }
        if (!switched) {
            showKeyboardPicker()
        }
    }

    private fun showKeyboardPicker() {
        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        imm.showInputMethodPicker()
    }

    private fun triggerQuickSync() {
        if (repository.getRemoteManifestUrl().isBlank()) {
            Toast.makeText(this, "DA 앱에서 원격 팩 주소를 먼저 설정해 주세요.", Toast.LENGTH_SHORT).show()
            return
        }
        Toast.makeText(this, "새 이모티콘 확인 중...", Toast.LENGTH_SHORT).show()
        ioExecutor.execute {
            val (ok, msg) = repository.syncRemotePacks()
            mainHandler.post {
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
                if (ok) reloadPacksAndRender()
            }
        }
    }

    companion object {
        private const val TAB_RECENT = "__recent__"
        private const val TAB_AEGYO_DEFAULT = "aegyo"
    }
}
