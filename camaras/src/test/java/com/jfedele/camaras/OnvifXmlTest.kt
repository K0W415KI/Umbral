package com.jfedele.camaras

import java.time.Instant
import java.util.Base64
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OnvifXmlTest {

    @Test
    fun `digest coincide con el ejemplo de la guia de programadores de ONVIF`() {
        val nonce = Base64.getDecoder().decode("LKqI6G/AikKCQrN0zqZFlg==")
        val xml = OnvifXml.seguridad("user", "userpassword", nonce, Instant.parse("2010-09-16T07:50:45Z"))
        assertTrue(xml, xml.contains(">tuOSpGlFlIXsozq4HFNeeGeFLEI=</Password>"))
        assertTrue(xml.contains(">2010-09-16T07:50:45Z</Created>"))
        assertTrue(xml.contains(">LKqI6G/AikKCQrN0zqZFlg==</Nonce>"))
    }

    @Test
    fun `lee la hora UTC que devuelve Thingino`() {
        // Respuesta real de la cámara (reloj desfasado, sin NTP).
        val xml = """<tds:SystemDateAndTime><tt:DateTimeType>Manual</tt:DateTimeType><tt:UTCDateTime><tt:Time>""" +
            """<tt:Hour>5</tt:Hour><tt:Minute>54</tt:Minute><tt:Second>44</tt:Second></tt:Time><tt:Date><tt:Year>2026</tt:Year>""" +
            """<tt:Month>11</tt:Month><tt:Day>5</tt:Day></tt:Date></tt:UTCDateTime><tt:LocalDateTime><tt:Time><tt:Hour>2</tt:Hour>""" +
            """<tt:Minute>0</tt:Minute><tt:Second>0</tt:Second></tt:Time><tt:Date><tt:Year>2020</tt:Year><tt:Month>1</tt:Month>""" +
            """<tt:Day>1</tt:Day></tt:Date></tt:LocalDateTime></tds:SystemDateAndTime>"""
        assertEquals(Instant.parse("2026-11-05T05:54:44Z").toEpochMilli(), OnvifXml.leerHoraUtc(xml))
    }

    @Test
    fun `lee perfiles y presets con cualquier prefijo`() {
        val perfiles = """<trt:GetProfilesResponse><trt:Profiles fixed="true" token="Profile_000"><tt:Name>main</tt:Name>""" +
            """</trt:Profiles><trt:Profiles token="Profile_001"></trt:Profiles></trt:GetProfilesResponse>"""
        assertEquals(listOf("Profile_000", "Profile_001"), OnvifXml.leerPerfiles(perfiles))

        val presets = """<tptz:GetPresetsResponse><tptz:Preset token="home"><tt:Name>home</tt:Name></tptz:Preset>""" +
            """<tptz:Preset token="1"><tt:Name>Portón &amp; vereda</tt:Name><tt:PTZPosition/></tptz:Preset>""" +
            """<tptz:Preset token="2"></tptz:Preset></tptz:GetPresetsResponse>"""
        assertEquals(
            listOf(Preset("home", "home"), Preset("1", "Portón & vereda"), Preset("2", "2")),
            OnvifXml.leerPresets(presets),
        )
    }

    @Test
    fun `movimiento con punto decimal y limitado a -1 a 1`() {
        val xml = OnvifXml.continuousMove("P<0>", 0.5f, -3f)
        assertTrue(xml, xml.contains("""x="0.50" y="-1.00""""))
        assertTrue(xml.contains("<ProfileToken>P&lt;0&gt;</ProfileToken>"))
    }

    @Test
    fun `reconoce errores de autenticacion y lee el texto de la falla`() {
        val falla = """<SOAP-ENV:Fault><SOAP-ENV:Code><SOAP-ENV:Subcode><SOAP-ENV:Value>ter:NotAuthorized</SOAP-ENV:Value>""" +
            """</SOAP-ENV:Subcode></SOAP-ENV:Code><SOAP-ENV:Reason><SOAP-ENV:Text xml:lang="en">Sender not authorized</SOAP-ENV:Text>""" +
            """</SOAP-ENV:Reason></SOAP-ENV:Fault>"""
        assertTrue(OnvifXml.esErrorDeAutenticacion(falla))
        assertEquals("Sender not authorized", OnvifXml.leerFalla(falla))
    }
}
