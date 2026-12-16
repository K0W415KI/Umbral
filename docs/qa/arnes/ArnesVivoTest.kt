package com.jfedele.central

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Arnés vivo (NO se commitea): una Central 1.7 de verdad en puertos fijos para manejarla desde Umbral y Playwright. */
@RunWith(AndroidJUnit4::class)
class ArnesVivoTest {
    @Test fun centralViva() {
        val dir = File("/tmp/claude-0/s/972389991759/scratchpad")
        val log = File(dir, "arnes-auth.log").apply { writeText("") }
        File(dir, "arnes.stop").delete()
        fun viejo(id: String, nombre: String, clave: String, admin: Boolean, creado: Long) =
            JSONObject().put("id", id).put("nombre", nombre).put("app", "wol").put("hash", Contrasenas.sha256(clave)).put("creado", creado)
                .put("ultimo", creado).put("modelo", "Moto $nombre").put("admin", admin).put("lugar", JSONObject.NULL)
        val viejos = JSONArray().put(viejo("a1", "Juan", "clave-juan-16-0123456789abcdef", true, 10))
            .put(viejo("b2", "Mamá", "clave-mama-16-0123456789abcdef", false, 20))
        val c = CasaDePrueba(
            dispositivosViejos = viejos.toString(),
            reloj = CasaDePrueba.Reloj(System.currentTimeMillis()),
            iteraciones = 20_000,
            puertos = intArrayOf(48812, 48813, 48814),
            panel = File("/home/user/umbral-central/app/src/main/assets/panel"),
            direcciones = listOf("127.0.0.1"),
            puertoAnunciado = 48813,
            alAutenticar = { cred, rol -> synchronized(log) { log.appendText("$cred\t$rol\n") } },
        )
        c.relojServidor.ahora = System.currentTimeMillis()
        c.datos.cuenta.crear("Panel.Casa", "clave-del-panel-1")
        File(dir, "arnes.json").writeText(JSONObject()
            .put("casa", c.puertoCasa).put("tailscale", c.puertoTailscale).put("pasarela", c.pasarela.puertoReal)
            .put("claveJuan", "clave-juan-16-0123456789abcdef").put("claveMama", "clave-mama-16-0123456789abcdef")
            .put("claveQr", c.claveQr).put("claveAdmin", c.claveAdmin).toString())
        val hasta = System.currentTimeMillis() + 25 * 60_000
        // El reloj del servidor avanza solo (bloqueo por IP real).
        while (System.currentTimeMillis() < hasta && !File(dir, "arnes.stop").exists()) {
            c.relojServidor.ahora = System.currentTimeMillis()
            c.reloj.ahora = System.currentTimeMillis()
            Thread.sleep(200)
        }
        File(dir, "arnes-grupo.json").writeText(c.guardaGrupo.grupo ?: "null")
        c.cerrar()
    }
}
