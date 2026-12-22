package com.jfedele.wol

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.captureRoboImage
import com.jfedele.wol.ui.WolTheme
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w400dp-h860dp-xxhdpi")
class ScreenshotTest {
    @get:Rule val rule = createComposeRule()

    private val pcs = listOf(
        Pc("a", "PC Escritorio", "1C:69:7A:0B:2F:4D", checkHost = "192.168.1.50", monitor = MonitorFixtures.link),
        Pc("b", "Notebook trabajo", "A4:BB:6D:12:90:EE", checkHost = "192.168.1.61"),
        Pc("c", "Servidor Plex", "00:11:32:AB:CD:01", checkHost = "192.168.1.10"),
        Pc("d", "PC del living", "70:85:C2:44:10:9F"),
        Pc("e", "PC de la oficina", "70:85:C2:44:10:A0", checkHost = "192.168.1.70"),
    )
    private val states = mapOf(
        "a" to PcUi(Phase.ONLINE, estado = MonitorFixtures.estado),
        "e" to PcUi(Phase.WAKING, System.currentTimeMillis() - 23_000),
        "b" to PcUi(Phase.OFFLINE),
        "c" to PcUi(Phase.ONLINE),
        "d" to PcUi(Phase.SENT),
    )

    private fun shot(name: String, dark: Boolean, content: @Composable () -> Unit) {
        rule.setContent {
            WolTheme(dark = dark) {
                Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) { content() }
            }
        }
        rule.mainClock.advanceTimeBy(1500)
        rule.onRoot().captureRoboImage("../screenshots/$name.png")
    }

    @Composable private fun home(list: List<Pc>, wifi: Boolean = true) = WolScreen(
        list, states, wifi, false, SnackbarHostState(), {}, {}, {}, {}, {},
    )

    private val ahora = 1_765_800_000_000L
    private val grupo = Grupo(
        yo = "m1", administro = true,
        miembros = listOf(
            Miembro("m1", "Juan", "motorola moto edge 60", admin = true, lugar = "casa", ultimo = ahora - 2 * 60_000),
            Miembro("m2", "Ana", "samsung SM-S911B", admin = true, lugar = "afuera", ultimo = ahora - 12 * 60_000),
            Miembro("m3", "Tomi", "motorola moto g54", admin = false, lugar = "casa", ultimo = ahora - 6 * 60_000),
            Miembro("m4", "Abuela", "samsung SM-A155M", admin = false, lugar = "casa", ultimo = ahora - 5 * 3_600_000),
        ),
    )

    // Central issue #10: sacar el último dispositivo de alguien que administra.
    private val celularViejo = DispositivoCasa("d1", "motorola edge 60 fusion", ahora - 3 * 86_400_000L)
    private val registroViejo = Miembro("p1", "Juan (celular viejo)", "motorola edge 60 fusion", admin = true, lugar = null,
        ultimo = celularViejo.ultimo, usuario = "juan", permisos = PermisosCasa.TODOS, dispositivos = listOf(celularViejo))

    @Test fun sacarUltimoDispositivoDark() = shot("18_sacar_ultimo_dispositivo", true) {
        ConfirmarSacarDispositivo(registroViejo, celularViejo, {}, {}, {}, ahora)
    }

    @Test fun revocarUltimoDispositivoDark() = shot("19_revocar_ultimo_dispositivo", true) {
        ConfirmarRevocar(
            AdminDispositivo("d1", "Juan", "wol", ahora - 4 * 86_400_000L, ahora - 3 * 86_400_000L,
                "motorola edge 60 fusion", "p1", admin = true, tieneUsuario = true, unico = true),
            onRevocar = {}, onSacarPersona = {}, onCancelar = {},
        )
    }

    @Test fun casaDark() = shot("11_casa", true) { CasaContent(CasaUi(grupo), hayCentral = true, ahora = ahora) }
    @Test fun casaLight() = shot("12_casa_claro", false) {
        CasaContent(CasaUi(grupo.copy(yo = "m3", administro = false)), hayCentral = true, ahora = ahora)
    }
    @Test fun homeDark() = shot("1_inicio_oscuro", true) { home(pcs) }
    @Test fun homeLight() = shot("2_inicio_claro", false) { home(pcs) }
    @Test fun emptyDark() = shot("3_vacio", true) { home(emptyList()) }
    @Test fun centralLoginDark() = shot("9_central_entrar", true) {
        CentralAdminContent(AdminUi(sesion = false))
    }

    @Test fun centralAdminDark() = shot("10_central_admin", true) {
        val now = System.currentTimeMillis()
        CentralAdminContent(
            AdminUi(
                sesion = true, usuario = "ana",
                info = AdminInfo(
                    "SM-A055M", "14", "1.0", 47812, listOf("100.64.0.10", "192.168.0.60"), now - 3_600_000,
                    AdminBateria(80, true, 31.5, "buena"),
                    AdminSalud(true, true, true, -42, true, now - 7_200_000),
                    listOf(
                        AdminAcceso(now - 60_000, "100.64.0.20", true, "GET", "/api/v1/equipos/pc", false),
                        AdminAcceso(now - 75_000, "100.64.0.20", true, "POST", "/api/v1/equipos/pc/encender", false),
                    ),
                ),
                equipos = listOf(
                    AdminEquipo("pc", "PC-ESCRITORIO", "02:1A:2B:3C:4D:5E", "192.168.0.50", 3389, true),
                    AdminEquipo("nb", "Notebook", "A4:BB:6D:12:90:EE", "192.168.0.20", 3389, false),
                ),
                camaras = listOf(AdminCamara("frente-a1b2", "Frente", "192.168.0.70", 554, 80, "admin", true)),
                busqueda = AdminBusqueda(
                    false, now - 3_600_000,
                    listOf(AdminEncontrada("2419d68a", "192.168.0.71", 80, "Thingino", "T31", now - 3_600_000, now - 3_600_000)),
                ),
                dispositivos = listOf(
                    AdminDispositivo("d1", "motorola moto edge 60", "wol", now - 7_200_000, now - 60_000),
                    AdminDispositivo("d2", "motorola moto edge 60", "camaras", now - 3_600_000, now - 120_000),
                ),
                actualizacion = AdminActualizacion("1.3.0", null, true, now - 600_000, "Actualizada sola a 1.3.0", false),
            ),
        )
    }

    @Test fun unirseDark() = shot("14_unirse", true) {
        UnirseContent(
            Invitacion("Casa Fedele", listOf("100.64.0.10"), 47812, "c".repeat(32)),
            reemplaza = null, paso = PasoUnirse.DATOS, problema = null,
        )
    }

    @Test fun invitarDark() = shot("15_invitar", true) {
        InvitarForm(
            equipos = listOf(Elegible("pc", "PC-ESCRITORIO"), Elegible("nb", "Notebook")),
            camaras = listOf(Elegible("c1", "Entrada"), Elegible("c2", "Patio")),
            enviando = false, problema = null, onCancelar = {}, onInvitar = { _, _, _, _ -> },
        )
    }

    @Test fun invitacionCreadaDark() = shot("16_invitacion_creada", true) {
        InvitacionLista(
            InvitacionCreada("i1", "Mamá", "umbral://unirse?v=1&n=SM-A055M&h=100.64.0.10&p=47812&c=${"c".repeat(43)}", 0),
            48, "https://login.tailscale.com/admin/invite/abc123", {}, {}, {}, {},
        )
    }

    @Test fun casaSinUsuarioDark() = shot("17_casa_crear_usuario", true) {
        CasaContent(
            CasaUi(grupo.copy(yo = "m3", administro = false, tieneUsuario = false,
                permisos = PermisosCasa(equipos = setOf("pc"), monitor = false, presencia = true))),
            hayCentral = true, ahora = ahora,
        )
    }

    @Test fun redDeCasaDark() = shot("13_red_de_casa", true) {
        CentralAdminContent(
            AdminUi(
                sesion = true,
                equipos = listOf(AdminEquipo("pc", "PC-ESCRITORIO", "02:1A:2B:3C:4D:5E", "192.168.0.50", 3389, true)),
                router = AdminRouter(true, "https://192.168.0.1", "admin", true),
                red = listOf(
                    AdminEquipoRed("02:1A:2B:3C:4D:5E", "192.168.0.50", "PC-ESCRITORIO", true, "Ethernet"),
                    AdminEquipoRed("3E:91:0A:22:7C:10", "192.168.0.60", "Galaxy-A05", true, "WiFi"),
                    AdminEquipoRed("5A:12:B4:9E:01:77", "192.168.0.64", "moto-edge", true, "WiFi"),
                    AdminEquipoRed("02:00:5E:10:00:01", "192.168.0.72", "Camara-Living", true, "WiFi"),
                    AdminEquipoRed("AC:DE:48:00:11:22", "192.168.0.33", "Notebook", false, "WiFi"),
                ),
            ),
        )
    }

    @Test fun updateDark() = shot("8_actualizacion", true) {
        WolScreen(
            pcs, states, true, false, SnackbarHostState(), {}, {}, {}, {}, {},
            update = UpdateUi(Release("1.2", "https://example.com/wol.apk", 0, "")),
        )
    }

    @Test fun discoveryDark() = shot("4_busqueda", true) {
        DiscoveryContent(
            devices = sortDevices(listOf(
                FoundDevice("192.168.1.50", "DESKTOP-JF01", "1C:69:7A:0B:2F:4D", 3389),
                FoundDevice("192.168.1.10", "PLEX-SRV", "00:11:32:AB:CD:01", 445),
                FoundDevice("192.168.1.34", null, null, 22),
            )),
            knownMacs = setOf("00:11:32:AB:CD:01"),
            running = true, progress = 0.62f, error = null,
            onRetry = {}, onPick = {}, onManual = {},
        )
    }

    @Test fun monitorDark() = shot("6_monitor_oscuro", true) {
        MonitorContent(pcs[0], states.getValue("a"), java.time.ZoneId.of("America/Argentina/Buenos_Aires"))
    }

    @Test fun monitorLight() = shot("7_monitor_claro", false) {
        MonitorContent(pcs[0], states.getValue("a"), java.time.ZoneId.of("America/Argentina/Buenos_Aires"))
    }

    @Test fun editorDark() = shot("5_editor", true) {
        PcEditorContent(
            EditorTarget(Pc(name = "DESKTOP-JF01", mac = "1C:69:7A:0B:2F:4D", checkHost = "192.168.1.50"), isNew = true),
            onSave = {}, onDelete = null, onCancel = {},
        )
    }
}
