package com.jfedele.wol

import kotlin.math.sin

/** Respuesta de ejemplo de `GET /api/v1/estado`, con la forma exacta que arma `lib/remoto/api.dart` del Monitor. */
object MonitorFixtures {
    private fun serie(base: Double, amp: Double, phase: Double, gapAt: Int? = null, ramp: Double = 0.0) = (0 until 120).joinToString(",") { i ->
        if (gapAt != null && i in gapAt until gapAt + 3) "null"
        else "%.1f".format(java.util.Locale.ROOT, (base + amp * sin(i / 9.0 + phase) + if (i > 100) (i - 100) * ramp else 0.0).coerceIn(0.0, 100.0))
    }

    val json = """
    {
      "api": 1, "app": "monitor-sistema", "version": "2.3.0", "equipo": "DESKTOP-JF01",
      "hora": "2026-12-14T17:32:05.120Z", "lectura": "2026-12-14T17:32:04.000Z",
      "aprendiendo": null,
      "cpu": {"uso": 64.2, "temp": 81.4, "potencia": 72.5, "ghz": 4.21, "presion": "elevada"},
      "memoria": {"usada": 13314398618, "total": 34359738368, "comprometida": 20000000000, "comprometidaTotal": 40000000000},
      "gpus": [
        {"nombre": "Intel UHD 770", "integrada": true, "carga": 3.0, "temp": null, "memUsadaMB": 300, "memTotalMB": 2048},
        {"nombre": "RTX 4070", "integrada": false, "carga": 41.0, "temp": 58.0, "memUsadaMB": 4100, "memTotalMB": 12282}
      ],
      "bateria": null,
      "discos": [
        {"nombre": "Samsung 980 PRO", "unidades": ["C"], "libre": 64424509440, "total": 1000204886016, "temp": 47.0, "vida": 96.0, "fallo": false},
        {"nombre": "WD Blue", "unidades": ["D"], "libre": 1395864371200, "total": 2000398934016, "temp": null, "vida": null, "fallo": false}
      ],
      "apps": [
        {"nombre": "Chrome", "procesos": 23, "cpu": 38.4, "memoria": 3221225472},
        {"nombre": "Visual Studio", "procesos": 4, "cpu": 12.1, "memoria": 2147483648},
        {"nombre": "Teams", "procesos": 6, "cpu": 4.0, "memoria": 1073741824}
      ],
      "incidentes": [
        {"id": "cpu-1", "tipo": "cpu", "nivel": "advertencia", "desde": "2026-12-14T17:21:00.000Z",
         "titulo": "La CPU viene más alta de lo normal", "dato": "64 % hace 11 min", "causa": "Chrome", "unidad": null},
        {"id": "esp-C", "tipo": "espacio", "nivel": "critico", "desde": "2026-12-14T16:02:00.000Z",
         "titulo": "C: se llena en 3 días", "dato": "60 GB libres", "causa": null, "unidad": "C"}
      ],
      "serie": {"pasoSeg": 30, "cpu": [${serie(28.0, 10.0, 0.0, gapAt = 40, ramp = 1.6)}], "ram": [${serie(37.0, 2.0, 1.0)}],
                "temp": [], "gpu": []}
    }
    """.trimIndent()

    val estado: Estado get() = Monitor.parseEstado(json)

    val link = MonitorLink(listOf("192.168.1.50", "100.101.7.3"), 47811, "Qk1tY3J0eV9jbGF2ZV9kZV9wcnVlYmFfMTIz")

}
