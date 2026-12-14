package com.jfedele.wol

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jfedele.wol.ui.Tabular

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PcEditorSheet(
    target: EditorTarget,
    onDismiss: () -> Unit,
    onSave: (Pc) -> Unit,
    onDelete: (() -> Unit)?,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        PcEditorContent(target, onSave, onDelete, onCancel = onDismiss)
    }
}

@Composable
fun PcEditorContent(
    target: EditorTarget,
    onSave: (Pc) -> Unit,
    onDelete: (() -> Unit)?,
    onCancel: () -> Unit,
) {
    val initial = target.pc
    var name by rememberSaveable { mutableStateOf(initial.name) }
    var mac by rememberSaveable { mutableStateOf(initial.mac) }
    var checkHost by rememberSaveable { mutableStateOf(initial.checkHost) }
    var checkPort by rememberSaveable { mutableStateOf(initial.checkPort.toString()) }
    var host by rememberSaveable { mutableStateOf(initial.host) }
    var port by rememberSaveable { mutableStateOf(initial.port.toString()) }
    var advanced by rememberSaveable { mutableStateOf(initial.host.isNotBlank() || initial.port != 9) }
    var attempted by rememberSaveable { mutableStateOf(false) }
    var linked by rememberSaveable { mutableStateOf(initial.monitor != null) }

    val nameErr = name.isBlank()
    val macErr = !WakeOnLan.isValidMac(mac)
    val checkPortErr = checkPort.toIntOrNull() !in 1..65535
    val portErr = port.toIntOrNull() !in 1..65535
    val nameFocus = remember { FocusRequester() }
    val macFocus = remember { FocusRequester() }
    val checkPortFocus = remember { FocusRequester() }

    Column(
        Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .imePadding()
            .padding(horizontal = 24.dp)
            .padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            if (target.isNew) "Agregar equipo" else "Editar equipo",
            style = MaterialTheme.typography.headlineSmall,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.semantics { heading() },
        )
        Spacer(Modifier.height(12.dp))

        SectionLabel("Equipo")
        OutlinedTextField(
            value = name, onValueChange = { name = it },
            label = { Text("Nombre") },
            placeholder = { Text("PC Escritorio") },
            singleLine = true,
            isError = attempted && nameErr,
            supportingText = { if (attempted && nameErr) Text("Poné un nombre para reconocerlo") },
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().focusRequester(nameFocus),
        )
        OutlinedTextField(
            value = mac, onValueChange = { mac = it.uppercase() },
            label = { Text("Dirección MAC") },
            placeholder = { Text("AA:BB:CC:DD:EE:FF") },
            singleLine = true,
            textStyle = LocalTextStyle.current.merge(Tabular),
            isError = attempted && macErr,
            supportingText = {
                Text(
                    if (attempted && macErr) "Tienen que ser 12 dígitos hexadecimales, ej. 1C:69:7A:0B:2F:4D"
                    else "En la PC: ipconfig /all → «Dirección física»"
                )
            },
            keyboardOptions = KeyboardOptions(
                capitalization = KeyboardCapitalization.Characters, autoCorrectEnabled = false,
                keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next,
            ),
            modifier = Modifier.fillMaxWidth().focusRequester(macFocus),
        )

        Spacer(Modifier.height(8.dp))
        SectionLabel("Ver si está encendida", optional = true)
        OutlinedTextField(
            value = checkHost, onValueChange = { checkHost = it.trim() },
            label = { Text("IP de la PC") },
            placeholder = { Text("192.168.1.50") },
            singleLine = true,
            textStyle = LocalTextStyle.current.merge(Tabular),
            supportingText = { Text("Reservala en el router para que no cambie") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
            value = checkPort, onValueChange = { checkPort = it.filter(Char::isDigit) },
            label = { Text("Puerto TCP") },
            singleLine = true,
            isError = attempted && checkPortErr,
            supportingText = {
                Text(if (attempted && checkPortErr) "Tiene que ser un número entre 1 y 65535"
                     else "3389 Escritorio remoto · 445 Carpetas · 22 SSH")
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().focusRequester(checkPortFocus),
        )

        val link = initial.monitor
        if (link != null && linked) {
            Spacer(Modifier.height(8.dp))
            SectionLabel("Monitor del sistema")
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Insights, null, Modifier.size(20.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Vinculado", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        link.hosts.joinToString(" · ") + " · puerto ${link.port}",
                        style = MaterialTheme.typography.bodySmall.merge(Tabular),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(onClick = { linked = false }) { Text("Desvincular") }
            }
        }

        // Opciones avanzadas: divulgación progresiva
        val rotation by animateFloatAsState(if (advanced) 180f else 0f, label = "chevron")
        Surface(
            onClick = { advanced = !advanced },
            shape = MaterialTheme.shapes.small,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Opciones avanzadas", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                    Text(
                        "Para encenderla desde fuera de casa",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    Icons.Rounded.ExpandMore,
                    contentDescription = if (advanced) "Ocultar opciones avanzadas" else "Mostrar opciones avanzadas",
                    modifier = Modifier.rotate(rotation),
                )
            }
        }
        AnimatedVisibility(advanced) {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                OutlinedTextField(
                    value = host, onValueChange = { host = it.trim() },
                    label = { Text("Destino") },
                    placeholder = { Text("Vacío = tu red Wi-Fi") },
                    singleLine = true,
                    supportingText = { Text("IP pública o DDNS con el puerto UDP redirigido en el router") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = port, onValueChange = { port = it.filter(Char::isDigit) },
                    label = { Text("Puerto UDP") },
                    singleLine = true,
                    isError = attempted && portErr,
                    supportingText = {
                        Text(if (attempted && portErr) "Tiene que ser un número entre 1 y 65535" else "Normalmente 9")
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onCancel, modifier = Modifier.weight(1f).height(52.dp)) { Text("Cancelar") }
            Button(
                onClick = {
                    attempted = true
                    when {
                        nameErr -> nameFocus.requestFocus()
                        macErr -> macFocus.requestFocus()
                        checkPortErr -> checkPortFocus.requestFocus()
                        portErr -> advanced = true
                        else -> onSave(
                            initial.copy(
                                name = name.trim(), mac = WakeOnLan.normalizeMac(mac),
                                checkHost = checkHost, checkPort = checkPort.toInt(),
                                host = host, port = port.toInt(),
                                monitor = if (linked) initial.monitor else null,
                            )
                        )
                    }
                },
                modifier = Modifier.weight(1f).height(52.dp),
            ) { Text("Guardar") }
        }

        if (onDelete != null) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(8.dp))
            TextButton(
                onClick = onDelete,
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) {
                Icon(Icons.Rounded.Delete, null, Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("Eliminar equipo")
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String, optional: Boolean = false) {
    Row(Modifier.padding(top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text.uppercase(), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.semantics { heading() },
        )
        if (optional) {
            Spacer(Modifier.width(8.dp))
            Text("Opcional", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
