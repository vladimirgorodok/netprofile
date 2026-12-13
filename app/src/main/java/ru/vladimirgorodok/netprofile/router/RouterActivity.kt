package ru.vladimirgorodok.netprofile.router

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class RouterActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val gateway = RouterGatewayReader.read(this)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    RouterScreen(gateway)
                }
            }
        }
    }
}

@Composable
private fun RouterScreen(gateway: RouterGateway?) {
    val context = LocalContext.current
    var snapshot by remember { mutableStateOf<RouterSnapshot?>(null) }
    var rate by remember { mutableStateOf<PonRate?>(null) }
    var loading by remember { mutableStateOf(true) }
    var error by remember { mutableStateOf<String?>(null) }
    var refreshKey by remember { mutableIntStateOf(0) }
    val repository = remember(gateway) { gateway?.let { RouterRepository(it) } }
    val scope = rememberCoroutineScope()

    val loginLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) {
        refreshKey++
    }

    LaunchedEffect(repository, refreshKey) {
        val repo = repository ?: return@LaunchedEffect
        loading = true
        error = null
        try {
            val loaded = repo.load()
            snapshot = loaded
            rate = null
            loading = false
            if (!loaded.loginRequired) {
                while (true) {
                    delay(5_000)
                    repo.samplePon()?.let { rate = it }
                }
            }
        } catch (e: RouterException) {
            error = e.message
            loading = false
        } catch (e: Exception) {
            error = "Не удалось получить данные: ${e.message ?: e.javaClass.simpleName}"
            loading = false
        }
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Роутер",
                style = MaterialTheme.typography.headlineSmall,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { refreshKey++ }, enabled = !loading) {
                Text("Обновить")
            }
        }
        Text(
            gateway?.let { "Шлюз ${it.gateway} · ${transportLabel(it.transport)}" }
                ?: "Локальная сеть не найдена",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(12.dp))

        when {
            gateway == null -> MessageCard(
                title = "Нет подключения к роутеру",
                text = "Подключите телефон к Wi-Fi или Ethernet этого роутера и обновите экран. " +
                    "Мобильный интернет и VPN не используются.",
            )
            loading && snapshot == null -> Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            error != null && snapshot == null -> MessageCard(
                title = "Роутер не отвечает",
                text = error ?: "",
                action = {
                    Button(onClick = { refreshKey++ }) { Text("Повторить") }
                },
            )
            snapshot != null -> RouterContent(
                snapshot = snapshot!!,
                rate = rate,
                onLogin = {
                    loginLauncher.launch(
                        Intent(context, RouterLoginActivity::class.java)
                            .putExtra(RouterLoginActivity.EXTRA_GATEWAY, gateway.gateway),
                    )
                },
                onLogout = {
                    scope.launch {
                        repository?.logout()
                        snapshot = null
                        rate = null
                        refreshKey++
                    }
                },
            )
        }
    }
}

@Composable
private fun RouterContent(
    snapshot: RouterSnapshot,
    rate: PonRate?,
    onLogin: () -> Unit,
    onLogout: () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (snapshot.loginRequired) {
            item {
                Card(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text(
                            "Нужен вход в веб-интерфейс",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            "Откройте страницу роутера и войдите вручную. Пароль вводится только " +
                                "на странице роутера, приложение его не читает и не сохраняет.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(onClick = onLogin) { Text("Войти") }
                            OutlinedButton(onClick = onLogout) { Text("Сбросить сессию") }
                        }
                    }
                }
            }
        }

        item { OverviewCard(snapshot) }
        item { TrafficCard(snapshot, rate) }

        item {
            Text(
                "Устройства (${snapshot.clients.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(top = 4.dp),
            )
        }

        if (snapshot.clients.isEmpty()) {
            item {
                MessageCard(
                    title = "Список пуст",
                    text = if (snapshot.loginRequired) {
                        "После входа здесь появятся активные клиенты роутера."
                    } else {
                        "Роутер не вернул ни одного клиента. Проверьте, что устройства " +
                            "подключены к этой сети, и обновите экран."
                    },
                )
            }
        } else {
            items(snapshot.clients, key = { it.ip }) { client ->
                ClientCard(client)
            }
        }

        item {
            Text(
                "Прошивка TS-4022 не ведёт счётчики байт по отдельным клиентам. " +
                    "Приложение честно показывает «нет данных» вместо выдуманных значений. " +
                    "Общий трафик выше — это весь трафик PON-порта.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun OverviewCard(snapshot: RouterSnapshot) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                snapshot.info.model ?: "Роутер",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            InfoRow("Шлюз", snapshot.gateway.gateway)
            snapshot.gateway.localIp?.let { InfoRow("Адрес телефона", it) }
            InfoRow("Подключение", transportLabel(snapshot.gateway.transport))
            snapshot.info.softwareVersion?.let { InfoRow("Версия ПО", it) }
            snapshot.info.uptime?.let { InfoRow("Время работы", it) }
        }
    }
}

@Composable
private fun TrafficCard(snapshot: RouterSnapshot, rate: PonRate?) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                "Общий трафик PON",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            InfoRow("Получено", RouterParsers.formatBytes(snapshot.pon.bytesReceived))
            InfoRow("Отправлено", RouterParsers.formatBytes(snapshot.pon.bytesSent))
            InfoRow("Пакеты", packets(snapshot.pon))
            HorizontalDivider(modifier = Modifier.padding(vertical = 8.dp))
            InfoRow("Скорость входящая", RouterParsers.formatRate(rate?.receivedBps))
            InfoRow("Скорость исходящая", RouterParsers.formatRate(rate?.sentBps))
            Text(
                if (rate == null) {
                    "Скорость появится после второго замера (около 5 секунд)."
                } else {
                    "Скорость считается по приросту счётчиков PON между замерами."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp),
            )
        }
    }
}

@Composable
private fun ClientCard(client: RouterClient) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    client.ip,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    RouterParsers.interfaceLabel(client.interfaceName),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            InfoRow("MAC", client.mac)
            InfoRow("Источник", if (client.source == ClientSource.DHCP) "DHCP" else "ARP")
            if (client.source == ClientSource.DHCP) {
                InfoRow("Аренда", RouterParsers.formatLease(client.leaseSeconds))
            }
            InfoRow("Трафик", "нет данных")
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun MessageCard(
    title: String,
    text: String,
    action: (@Composable () -> Unit)? = null,
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodyMedium)
            if (action != null) {
                Spacer(Modifier.height(10.dp))
                action()
            }
        }
    }
}

private fun packets(stats: PonStats): String {
    val sent = stats.packetsSent
    val received = stats.packetsReceived
    return when {
        sent == null && received == null -> "—"
        sent == null -> "получено $received"
        received == null -> "отправлено $sent"
        else -> "отправлено $sent · получено $received"
    }
}

private fun transportLabel(transport: Transport): String = when (transport) {
    Transport.WIFI -> "Wi-Fi"
    Transport.ETHERNET -> "Ethernet"
    Transport.OTHER -> "сеть"
}
