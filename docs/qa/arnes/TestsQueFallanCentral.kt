    /** El diseño pide que un usuario inexistente no se delate ni por el mensaje ni por el código de respuesta. */
    @Test fun usuarioInexistenteYExistenteContestanIgualDespuesDeCincoFallos() {
        val c = nueva(CasaDePrueba())
        c.primerAdmin("juan", "una-clave-larga-1")
        fun respuestas(usuario: String) = (1..6).map {
            c.deApp("/api/v1/entrar", JSONObject().put("usuario", usuario).put("contrasena", "adivinanza-$it").put("dispositivo", "X"))
                .also { c.relojServidor.avanzar(61_000) }.let { r -> "${r.codigo} ${r.error}" }
        }
        val existe = respuestas("juan")
        val noExiste = respuestas("pedro")
        assertEquals("existe=$existe noExiste=$noExiste", noExiste, existe)
    }

    @Test fun usuarioBloqueadoNoContestaMasRapidoQueUnoInexistente() {
        val c = nueva(CasaDePrueba(iteraciones = Contrasenas.ITERACIONES))
        c.primerAdmin("juan", "una-clave-larga-1")
        fun entrar(u: String): Long {
            val t = System.nanoTime()
            c.deApp("/api/v1/entrar", JSONObject().put("usuario", u).put("contrasena", "adivinanza").put("dispositivo", "X"))
            c.relojServidor.avanzar(61_000)
            return (System.nanoTime() - t) / 1_000_000
        }
        repeat(5) { entrar("juan") }                      // queda bloqueado
        val bloqueado = (1..5).map { entrar("juan") }.sorted()[2]
        val inexistente = (1..5).map { entrar("pedro") }.sorted()[2]
        assertTrue("bloqueado=${bloqueado}ms inexistente=${inexistente}ms", bloqueado * 3 > inexistente)
    }

    /**
     * La clave fija del QR (rol CELULAR) no es de ninguna persona: no tiene permisos propios ni se corta al sacar a
     * alguien. El diseño de la 1.7 dice que sin invitación no se entra y que cada persona ve sólo lo suyo.
     */
    @Test fun laClaveDelQrNoSaltaLosPermisos() {
        val c = nueva(CasaDePrueba())
        c.primerAdmin()
        assertEquals("con la clave del QR no se debería poder encender equipos", 403, c.pedir("POST", "/api/v1/equipos/pc/encender", c.claveQr).codigo)
        assertTrue("con la clave del QR no se debería poder ver cámaras por la pasarela", c.video("patio", c.claveQr).startsWith("ERROR"))
    }