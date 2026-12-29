package io.github.nycerozz.vader4.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import io.github.nycerozz.vader4.PadViewModel
import io.github.nycerozz.vader4.Setup
import io.github.nycerozz.vader4.ShizukuWireless
import io.github.nycerozz.vader4.UiState
import vader4.core.Keys

/** O que precisa estar pronto para as macros tocarem por Bluetooth, com o estado de cada passo ao vivo. */
@Composable
fun Pairing(st: UiState, vm: PadViewModel) {
    val context = LocalContext.current
    val (pad, helper) = st.setup
    BackHandler { if (st.connecting == null) vm.closePairing() }
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 20.dp)) {
            Text("Usar por Bluetooth", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Note("O celular lê o controle, toca as macros e entrega o resultado ao jogo.")
            Spacer(Modifier.height(24.dp))

            Step(1, "Controle com a luz azul", pad == Setup.Pad.READY, "Controle conectado.") {
                Note(
                    if (pad == Setup.Pad.WRONG_MODE) "O controle está conectado com a luz branca. Nela, M1 a M4, C e Z não chegam ao celular. Segure o botão ◯ junto com o A até a luz ficar azul e pareie de novo."
                    else "Coloque a chave de trás em Bluetooth e segure o botão ◯ junto com o A até a luz ficar azul. Depois, pareie o controle nas configurações do celular.",
                )
                SideButton("Abrir Bluetooth", { context.open(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }, Modifier.fillMaxWidth())
            }
            Step(2, "Shizuku iniciado", helper >= Setup.Helper.DENIED, "Shizuku funcionando.") {
                if (helper == Setup.Helper.MISSING) {
                    Note("O Android só deixa ler e recriar o controle com a permissão de depuração. O Shizuku é um app gratuito que dá essa permissão, sem root.")
                    SideButton("Instalar o Shizuku", context::installShizuku, Modifier.fillMaxWidth())
                } else {
                    Note("Abra o Shizuku e inicie pela depuração sem fio. Ele mostra cada passo. No Android 10 ou mais antigo, isso precisa de um computador. Repita quando o celular reiniciar.")
                    SideButton("Abrir o Shizuku", { context.packageManager.getLaunchIntentForPackage(ShizukuWireless.SHIZUKU)?.let(context::open) }, Modifier.fillMaxWidth())
                }
            }
            Step(3, "Autorização para este app", helper == Setup.Helper.READY, "Autorizado.", last = true) {
                Note("O Shizuku pergunta se o Vader 4 Pro pode usar essa permissão.")
                if (helper == Setup.Helper.DENIED) SideButton("Autorizar", vm::allowHelper, Modifier.fillMaxWidth())
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), Arrangement.spacedBy(10.dp)) {
            st.error?.let { Note(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, Ink.alert) }
            if (st.connecting != null) Working(st.connecting, Modifier.heightIn(min = 50.dp))
            else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SideButton("Voltar", vm::closePairing, Modifier.weight(1f))
                MainButton("Ligar macros", vm::startWireless, Modifier.weight(1.6f), pad == Setup.Pad.READY && helper == Setup.Helper.READY)
            }
        }
    }
}

@Composable
private fun Step(number: Int, title: String, done: Boolean, result: String, last: Boolean = false, todo: @Composable () -> Unit) =
    Row(Modifier.fillMaxWidth().padding(bottom = if (last) 0.dp else 24.dp), Arrangement.spacedBy(16.dp)) {
        val color = if (done) keyColor(Keys.A) else Ink.bone
        Box(
            Modifier.size(32.dp).then(if (done) Modifier.background(color, CircleShape) else Modifier.border(2.dp, Ink.line, CircleShape))
                .clearAndSetSemantics { contentDescription = if (done) "Passo $number, pronto" else "Passo $number, falta fazer" },
            Alignment.Center,
        ) { Text(if (done) "✓" else "$number", style = MaterialTheme.typography.titleMedium, color = if (done) Ink.ground else color) }
        Column(Modifier.weight(1f).padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = if (done) Ink.quiet else Color.Unspecified)
            if (done) Note(result) else todo()
        }
    }

private fun Context.open(intent: Intent) = try {
    startActivity(intent)
    true
} catch (e: ActivityNotFoundException) {
    false
}

private fun Context.installShizuku() {
    val id = ShizukuWireless.SHIZUKU
    if (!open(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$id")))) open(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
}
