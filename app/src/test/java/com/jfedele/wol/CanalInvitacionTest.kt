package com.jfedele.wol

import org.junit.Assert.assertEquals
import org.junit.Test

/** m4: la Central 1.7.1 anota `invitacion_usada` (sólo para administradores); el aviso va con los de la casa. */
class CanalInvitacionTest {
    @Test fun laInvitacionUsadaVaAlCanalDeCasa() {
        assertEquals(CanalAviso.CASA, CanalAviso.de("invitacion_usada"))
        assertEquals(CanalAviso.CASA, CanalAviso.de("dispositivo_nuevo"))
    }
}
