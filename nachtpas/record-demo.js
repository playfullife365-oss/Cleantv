const { chromium } = require('playwright');
const path = require('path');
const OUT = path.join(__dirname, 'video-raw');
const PAGE = 'file://' + path.join(__dirname, 'index.html');

(async () => {
  const browser = await chromium.launch();
  const ctx = await browser.newContext({
    viewport: { width: 720, height: 1280 },
    recordVideo: { dir: OUT, size: { width: 720, height: 1280 } },
    colorScheme: 'dark',
  });
  const page = await ctx.newPage();
  page.on('pageerror', e => console.log('ERR', e.message));
  await page.goto(PAGE);
  await page.waitForTimeout(600);

  // Turn the concept page into a single phone on a stage, with captions and a tap marker.
  await page.evaluate(() => {
    const stage = document.querySelector('.stage');
    document.querySelectorAll('body > section, body > footer').forEach(s => (s.style.display = 'none'));
    document.body.appendChild(stage);
    stage.querySelector('.note').style.display = 'none';
    const css = document.createElement('style');
    css.textContent = `
      html,body{height:100%;overflow:hidden;background:#0c0b0b!important}
      body{margin:0}
      .stage{position:fixed;left:0;right:0;top:160px;display:flex;justify-content:center}
      .phone{width:360px!important;height:744px!important;transform:scale(1.36);transform-origin:top center;box-shadow:0 0 0 2px #2b2625,0 40px 80px -20px rgba(227,0,27,.35)!important}
      #cap{position:fixed;left:0;right:0;top:0;height:150px;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:6px;color:#f4f1ee;font-family:Inter,system-ui,sans-serif;text-align:center}
      #cap .brand{font:850 22px Archivo,sans-serif;font-stretch:72%;letter-spacing:.02em;color:#ff4a5c}
      #cap .t{font:800 40px/1.05 Archivo,sans-serif;font-stretch:72%;transition:opacity .35s}
      #cap .s{font-size:19px;color:#b9b0ab;transition:opacity .35s}
      #tap{position:fixed;width:46px;height:46px;margin:-23px 0 0 -23px;border-radius:50%;background:rgba(255,255,255,.28);border:3px solid rgba(255,255,255,.85);left:360px;top:1400px;transition:left .55s cubic-bezier(.3,.7,.2,1),top .55s cubic-bezier(.3,.7,.2,1),transform .15s;pointer-events:none;z-index:99}
      #tap.down{transform:scale(.7);background:rgba(227,0,27,.55)}
      #card{position:fixed;inset:0;background:#0c0b0b;display:flex;flex-direction:column;align-items:center;justify-content:center;gap:18px;color:#f4f1ee;font-family:Inter,sans-serif;z-index:100;transition:opacity .6s;pointer-events:none}
      #card .x{display:flex;gap:16px}
      #card .x i{display:block;width:44px;height:44px;position:relative}
      #card .x i::before,#card .x i::after{content:"";position:absolute;left:42%;top:-8%;width:16%;height:116%;background:#e3001b;transform:rotate(45deg)}
      #card .x i::after{transform:rotate(-45deg)}
      #card h1{font:850 96px/1 Archivo,sans-serif;font-stretch:72%;margin:10px 0 0}
      #card p{font-size:26px;color:#b9b0ab;margin:0}
    `;
    document.head.appendChild(css);
    const cap = document.createElement('div');
    cap.id = 'cap';
    cap.innerHTML = '<div class="brand">DOORHOP · AMSTERDAM</div><div class="t"></div><div class="s"></div>';
    document.body.appendChild(cap);
    const tap = document.createElement('div');
    tap.id = 'tap';
    document.body.appendChild(tap);
    const card = document.createElement('div');
    card.id = 'card';
    card.innerHTML = '<div class="x"><i></i><i></i><i></i></div><h1>DoorHop</h1><p>Ten clubs. One night. €29.</p>';
    document.body.appendChild(card);
    window.__cap = (t, s) => {
      const T = cap.querySelector('.t'), S = cap.querySelector('.s');
      T.style.opacity = 0; S.style.opacity = 0;
      setTimeout(() => { T.textContent = t; S.textContent = s; T.style.opacity = 1; S.style.opacity = 1; }, 350);
    };
  });

  const wait = ms => page.waitForTimeout(ms);
  const cap = (t, s) => page.evaluate(([t, s]) => window.__cap(t, s), [t, s]);
  const card = show => page.evaluate(v => (document.getElementById('card').style.opacity = v ? 1 : 0), show);
  async function tap(selector) {
    const el = page.locator(selector).first();
    const b = await el.boundingBox();
    const x = b.x + b.width / 2, y = b.y + b.height / 2;
    await page.evaluate(([x, y]) => { const t = document.getElementById('tap'); t.style.left = x + 'px'; t.style.top = y + 'px'; }, [x, y]);
    await wait(650);
    await page.evaluate(() => document.getElementById('tap').classList.add('down'));
    await wait(140);
    await el.evaluate(e => e.click());
    await page.evaluate(() => document.getElementById('tap').classList.remove('down'));
    await wait(250);
  }
  async function scrollView(to, steps = 30) {
    for (let i = 1; i <= steps; i++) {
      await page.evaluate(([to, k]) => { const v = document.getElementById('view'); v.scrollTop = to * k; }, [to, i / steps]);
      await wait(33);
    }
  }

  // Intro card
  await wait(1600);
  await card(false);
  await cap('Tonight', 'Live queues and pass spots at all ten clubs');
  await wait(2200);
  await scrollView(420, 45);
  await wait(800);
  await scrollView(0, 30);
  await wait(500);

  await cap('Filter by neighbourhood', 'Four walkable hubs across the city');
  await wait(900);
  await tap('.chips [data-h="Rembrandtplein"]');
  await wait(1500);
  await tap('.chips [data-h="Leidseplein"]');
  await wait(1500);
  await tap('.chips [data-h="All"]');
  await wait(900);

  await cap('Route', 'A crawl that works, with walking times and the ferry');
  await tap('.tabs [data-t="route"]');
  await wait(1600);
  await scrollView(300, 45);
  await wait(1400);

  await cap('Your pass', 'The door code changes every 15 seconds');
  await tap('.tabs [data-t="pass"]');
  await wait(3200);

  await cap('Scan in at the door', 'One entry per club, checked in seconds');
  await wait(600);
  await tap('#scan');
  await wait(2300);
  await tap('#scan');
  await wait(2500);

  await cap('Squad', 'See where your friends are and vote on the next club');
  await tap('.tabs [data-t="squad"]');
  await wait(3200);

  await cap('Your night so far', 'Checked-in clubs tick off as you go');
  await tap('.tabs [data-t="tonight"]');
  await wait(1200);
  await scrollView(260, 40);
  await wait(1800);

  await card(true);
  await wait(2600);

  const video = page.video();
  await ctx.close();
  console.log(await video.path());
  await browser.close();
})();
