package com.okhooni.daemoticon

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import java.util.concurrent.Executors

class MainActivity : AppCompatActivity() {

    private lateinit var repository: StickerRepository
    private lateinit var tvPackSummary: TextView
    private lateinit var tvImeStatus: TextView
    private lateinit var etRemoteUrl: EditText
    private lateinit var tvSyncStatus: TextView
    private lateinit var ivTestPreview: ImageView
    private val ioExecutor = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        repository = StickerRepository(this)
        tvPackSummary = findViewById(R.id.tvPackSummary)
        tvImeStatus = findViewById(R.id.tvImeStatus)
        etRemoteUrl = findViewById(R.id.etRemoteUrl)
        tvSyncStatus = findViewById(R.id.tvSyncStatus)
        ivTestPreview = findViewById(R.id.ivTestPreview)

        etRemoteUrl.setText(repository.getRemoteManifestUrl())

        findViewById<Button>(R.id.btnEnableKeyboard).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }

        findViewById<Button>(R.id.btnSelectKeyboard).setOnClickListener {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
        }

        findViewById<Button>(R.id.btnSyncRemote).setOnClickListener {
            val url = etRemoteUrl.text.toString().trim()
            repository.setRemoteManifestUrl(url)
            if (url.isBlank()) {
                tvSyncStatus.text = "원격 주소가 비워졌습니다."
                return@setOnClickListener
            }
            tvSyncStatus.text = "원격 이모티콘 팩 동기화 중..."
            ioExecutor.execute {
                val (_, msg) = repository.syncRemotePacks()
                runOnUiThread {
                    tvSyncStatus.text = msg
                    refreshStatus()
                }
            }
        }

        // Allow direct sticker commitContent testing right inside the app!
        val etTestInput = findViewById<EditText>(R.id.etTestInput)
        ViewCompat.setOnReceiveContentListener(
            etTestInput,
            arrayOf("image/png", "image/webp", "image/gif", "image/*")
        ) { _, payload ->
            val clip = payload.clip
            if (clip.itemCount > 0) {
                val uri = clip.getItemAt(0).uri
                if (uri != null) {
                    try {
                        contentResolver.openInputStream(uri)?.use { stream ->
                            val bmp = BitmapFactory.decodeStream(stream)
                            if (bmp != null) {
                                ivTestPreview.setImageBitmap(bmp)
                                ivTestPreview.visibility = View.VISIBLE
                                Toast.makeText(this, "전송 성공! 카톡에서도 동일하게 작동합니다.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    } catch (e: Exception) {
                        Toast.makeText(this, "미리보기 오류: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                    return@setOnReceiveContentListener null
                }
            }
            payload
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    private fun refreshStatus() {
        val packs = repository.loadAllPacks()
        val totalCount = packs.sumOf { it.stickers.size }
        tvPackSummary.text = "v0.1 Beta · ${packs.size}개 테마 (${totalCount}종)"

        val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        tvImeStatus.text = if (enabled) {
            "활성화 완료 — 이제 카톡에서 키보드 전환 버튼으로 DA를 선택하세요."
        } else {
            "아직 비활성화 상태 — 아래 버튼을 눌러 DA 키보드를 켜주세요."
        }
    }
}
