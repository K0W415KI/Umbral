const { chromium } = require('playwright');
const s = require('/tmp/claude-0/s/972389991759/scratchpad/arnes.json');
const base = `http://127.0.0.1:${s.casa}/`;
const out = [];
const log = (...a) => { out.push(a.join(' ')); console.log(...a); };
(async () => {
  const b = await chromium.launch();
  const ctx = await b.newContext({ locale: 'es-AR' });
  const p = await ctx.newPage();
  async function entrar(u, c) {
    await p.goto(base); await p.waitForSelector('#form-entrar:not([hidden])');
    await p.fill('#usuario', u); await p.fill('#contrasena', c);
    await p.click('#form-entrar button[type=submit]');
    await p.waitForTimeout(1500);
    const err = await p.$eval('#error-entrar', e => e.hidden ? null : e.textContent);
    const panel = await p.$eval('#panel', e => !e.hidden);
    return { err, panel };
  }
  log('1 cuenta única vieja (Panel.Casa) después de que Juan creó su usuario en Umbral:', JSON.stringify(await entrar('Panel.Casa', 'clave-del-panel-1')));
  log('2 miembro común (mama):', JSON.stringify(await entrar('mama', 'clave-de-mama-1')));
  const ok = await entrar('juan', 'una-clave-larga-1');
  await p.waitForTimeout(1500);
  log('3 admin juan:', JSON.stringify(ok), '|', await p.$eval('#cuenta-texto', e => e.textContent));
  await p.click('#cerrar-sesion').catch(() => p.click('#salir'));
  await p.waitForTimeout(800);
  for (let i = 1; i <= 6; i++) log(`4.${i} juan con contraseña mala:`, JSON.stringify(await entrar('juan', 'mala-mala-' + i)));
  log('5 juan con la buena estando bloqueado:', JSON.stringify(await entrar('juan', 'una-clave-larga-1')));
  for (let i = 1; i <= 6; i++) log(`6.${i} usuario inexistente (pedro):`, JSON.stringify(await entrar('pedro', 'mala-mala-' + i)));
  // QR de administración: entra directo; ¿se puede restablecer la contraseña de un admin?
  const q = await ctx.newPage();
  await q.goto(base + '#clave=' + encodeURIComponent(s.claveAdmin));
  await q.waitForTimeout(2500);
  log('7 con el QR: panel visible =', await q.$eval('#panel', e => !e.hidden),
      '| botón cambiar contraseña visible =', await q.$eval('#cambiar-contrasena', e => !e.hidden),
      '| cuenta =', await q.$eval('#cuenta-texto', e => e.textContent));
  const textos = await q.evaluate(() => document.body.innerText);
  log('7b ¿algo de restablecer/olvidé en el panel?', /restablec|olvid|recuper/i.test(textos));
  await q.screenshot({ path: '/tmp/claude-0/s/972389991759/scratchpad/panel-qr.png', fullPage: true });
  await b.close();
  require('fs').writeFileSync('/tmp/claude-0/s/972389991759/scratchpad/panel-qa.log', out.join('\n'));
})().catch(e => { console.error(e); process.exit(1); });
