const { chromium } = require('playwright');
const s = require('/tmp/claude-0/s/972389991759/scratchpad/arnes.json');
const base = `http://127.0.0.1:${s.casa}/`;
(async () => {
  const b = await chromium.launch();
  const q = await (await b.newContext({ locale: 'es-AR' })).newPage();
  await q.goto(base + '#clave=' + encodeURIComponent(s.claveAdmin));
  await q.waitForTimeout(3000);
  console.log('aviso del panel:', JSON.stringify(await q.$eval('#aviso', e => e.hidden ? null : e.textContent)));
  // La info del arnés es mínima (sin batería ni salud) y pintarInfo corta la carga: se pinta la cuenta a mano con la respuesta real.
  const cuenta = await q.evaluate(async () => { const c = await api('GET', '/api/v1/admin/usuario'); pintarCuenta(c); return c; });
  console.log('/admin/usuario con el QR:', JSON.stringify(cuenta));
  console.log('botón cambiar contraseña visible =', await q.$eval('#cambiar-contrasena', e => !e.hidden), '| texto =', JSON.stringify(await q.$eval('#cuenta-texto', e => e.textContent)));
  await b.close();
})().catch(e => { console.error(e); process.exit(1); });
