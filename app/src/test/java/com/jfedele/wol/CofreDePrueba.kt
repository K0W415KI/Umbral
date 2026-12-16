package com.jfedele.wol

/**
 * Cofre de mentira para las pruebas (Robolectric no tiene Android Keystore): «cifra» al revés. La llave protegida
 * sólo descifra con [identificado]; [perdida] simula que Android borró la llave (se sacó el bloqueo de pantalla) y
 * [deOtroCelular], un respaldo restaurado en otro celular, que no tiene ninguna de las dos llaves.
 */
class CofreDePrueba : Cofre {
    var identificado = false
    var perdida = false
    var deOtroCelular = false
    override fun cifrar(texto: String, protegida: Boolean): String =
        (if (protegida) Cofre.PROTEGIDA else Cofre.SIMPLE) + texto.reversed()
    override fun descifrar(cifrado: String): String {
        if (deOtroCelular) throw LlavePerdida()
        if (Cofre.esProtegida(cifrado)) {
            if (perdida) throw LlavePerdida()
            if (!identificado) throw NecesitaIdentificarse()
        }
        return cifrado.drop(3).reversed()
    }
    override fun llaveExiste(cifrado: String): Boolean = !deOtroCelular && !(perdida && Cofre.esProtegida(cifrado))
    var olvidoProtegida = false
    override fun olvidarLlaveProtegida() { olvidoProtegida = true; perdida = false }
}
