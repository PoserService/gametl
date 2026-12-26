package local.gametl

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.InputFilter
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {
    private lateinit var settings: AppSettings
    private lateinit var keyBox: LinearLayout
    private lateinit var model: EditText
    private lateinit var target: EditText
    private lateinit var game: EditText
    private lateinit var prompt: EditText
    private lateinit var balloonSize: EditText
    private lateinit var status: TextView
    private lateinit var logView: TextView
    private val keyFields = ArrayList<EditText>()

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)
        settings = AppSettings(this)
        buildScreen()
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
        }
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
        refreshLog()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun buildScreen() {
        val root = LinearLayout(this)
        root.orientation = LinearLayout.VERTICAL
        root.setPadding(dp(16), dp(16), dp(16), dp(24))

        root.addView(heading("GameTL — tradutor de jogos"))
        root.addView(
            text(
                "1) Permita sobrepor outros apps. 2) Cole sua chave do Gemini e salve. " +
                    "3) Toque em Ligar tradutor. 4) Abra o jogo e toque em TR na barrinha flutuante.",
            ),
        )
        status = text("")
        root.addView(status)
        root.addView(button("Permitir sobrepor outros apps") { openOverlaySettings() })

        root.addView(heading("Chaves de API do Gemini"))
        root.addView(text("A primeira é a principal. Se uma der limite de uso ou erro, a próxima é usada."))
        keyBox = LinearLayout(this)
        keyBox.orientation = LinearLayout.VERTICAL
        root.addView(keyBox)
        val saved = settings.keys
        if (saved.isEmpty()) addKeyRow("") else saved.forEach { addKeyRow(it) }
        root.addView(button("Adicionar chave de backup") { addKeyRow("") })

        root.addView(heading("Tradução"))
        model = field(root, "Modelo do Gemini", settings.model)
        target = field(root, "Traduzir para", settings.target)
        game = field(root, "Nome do jogo (opcional, ajuda nos nomes)", settings.game)
        prompt = field(root, "Prompt personalizado (opcional, até $MAX_PROMPT caracteres)", settings.prompt)
        prompt.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
        prompt.minLines = 4
        prompt.gravity = Gravity.TOP
        prompt.filters = arrayOf(InputFilter.LengthFilter(MAX_PROMPT))
        balloonSize = field(root, "Tamanho do texto dos balões (10 a 40)", settings.balloonSp.toString())
        balloonSize.inputType = InputType.TYPE_CLASS_NUMBER

        root.addView(button("Salvar") { save(); toast("Salvo.") })
        root.addView(button("Testar tradução") { testTranslation() })
        root.addView(button("Ligar tradutor") { startTranslator() })
        root.addView(button("Desligar tradutor") { stopTranslator() })

        root.addView(heading("Log"))
        root.addView(text("Se algo der errado, toque em Copiar log e cole na conversa."))
        logView = text("")
        logView.setTextIsSelectable(true)
        logView.textSize = 12f
        root.addView(logView)
        root.addView(button("Atualizar log") { refreshLog() })
        root.addView(button("Copiar log") { copyLog() })
        root.addView(button("Limpar log") { AppLog.clear(); refreshLog() })

        val scroll = ScrollView(this)
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun heading(label: String): TextView {
        val view = TextView(this)
        view.text = label
        view.textSize = 18f
        view.setPadding(0, dp(18), 0, dp(6))
        return view
    }

    private fun text(label: String): TextView {
        val view = TextView(this)
        view.text = label
        view.setPadding(0, dp(2), 0, dp(6))
        return view
    }

    private fun button(label: String, onClick: () -> Unit): Button {
        val view = Button(this)
        view.text = label
        view.isAllCaps = false
        view.setOnClickListener { onClick() }
        return view
    }

    private fun field(parent: LinearLayout, label: String, value: String): EditText {
        parent.addView(text(label))
        val input = EditText(this)
        input.setText(value)
        input.inputType = InputType.TYPE_CLASS_TEXT
        parent.addView(input, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        return input
    }

    private fun addKeyRow(value: String) {
        if (keyFields.size >= MAX_KEYS) {
            toast("No máximo $MAX_KEYS chaves.")
            return
        }
        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL
        val input = EditText(this)
        input.setText(value)
        input.hint = "Cole uma chave de API"
        input.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        input.setSingleLine(true)
        row.addView(input, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val remove = Button(this)
        remove.text = "Remover"
        remove.isAllCaps = false
        remove.setOnClickListener {
            keyFields.remove(input)
            keyBox.removeView(row)
        }
        row.addView(remove)
        keyBox.addView(row)
        keyFields.add(input)
    }

    private fun save() {
        settings.keys = keyFields.map { it.text.toString() }
        settings.model = model.text.toString().ifBlank { DEFAULT_MODEL }
        settings.target = target.text.toString().ifBlank { DEFAULT_TARGET }
        settings.game = game.text.toString()
        settings.prompt = prompt.text.toString()
        settings.balloonSp = balloonSize.text.toString().toIntOrNull() ?: 16
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    private fun refreshStatus() {
        val overlay = if (Settings.canDrawOverlays(this)) "permitido" else "AINDA NÃO permitido"
        val running = if (OverlayService.running) "ligado" else "desligado"
        status.text = "Sobrepor outros apps: $overlay\nTradutor: $running"
    }

    private fun refreshLog() {
        logView.text = AppLog.text().ifEmpty { "(vazio)" }
    }

    private fun copyLog() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("GameTL log", AppLog.text()))
        toast("Log copiado.")
    }

    private fun openOverlaySettings() {
        startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
    }

    private fun testTranslation() {
        save()
        toast("Testando…")
        Thread {
            val message = try {
                val result = Translator(AppSettings(this)).translate(listOf("こんにちは、勇者よ。魔王を倒してください。"))
                AppLog.add("Teste OK: ${result.firstOrNull()}")
                "Funcionou: ${result.firstOrNull()}"
            } catch (failure: TranslationFailure) {
                AppLog.add("Teste falhou: ${failure.message}")
                "Falhou: ${failure.message?.take(160)}"
            } catch (e: Exception) {
                AppLog.add("Teste falhou: ${e.javaClass.simpleName}: ${e.message}")
                "Falhou. Veja o log."
            }
            runOnUiThread {
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                refreshLog()
            }
        }.start()
    }

    private fun startTranslator() {
        save()
        if (!Settings.canDrawOverlays(this)) {
            toast("Primeiro permita sobrepor outros apps.")
            openOverlaySettings()
            return
        }
        if (settings.keys.isEmpty()) {
            toast("Adicione pelo menos uma chave de API.")
            return
        }
        val manager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val intent = if (Build.VERSION.SDK_INT >= 34) {
            manager.createScreenCaptureIntent(MediaProjectionConfig.createConfigForDefaultDisplay())
        } else {
            manager.createScreenCaptureIntent()
        }
        @Suppress("DEPRECATION")
        startActivityForResult(intent, REQUEST_CAPTURE)
    }

    private fun stopTranslator() {
        startService(Intent(this, OverlayService::class.java).setAction(OverlayService.ACTION_STOP))
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CAPTURE) return
        if (resultCode == RESULT_OK && data != null) {
            val intent = Intent(this, OverlayService::class.java)
                .putExtra(OverlayService.EXTRA_CODE, resultCode)
                .putExtra(OverlayService.EXTRA_DATA, data)
            startForegroundService(intent)
            AppLog.add("Pedido para ligar o tradutor enviado.")
            moveTaskToBack(true)
        } else {
            toast("A permissão de captura de tela foi negada.")
        }
    }

    companion object {
        private const val REQUEST_CAPTURE = 1
        private const val REQUEST_NOTIFICATIONS = 2
        private const val MAX_KEYS = 10
    }
}
