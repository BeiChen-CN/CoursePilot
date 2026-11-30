(() => {
  const $ = (sel, root = document) => root.querySelector(sel);
  const $$ = (sel, root = document) => Array.from(root.querySelectorAll(sel));
  const html = document.documentElement;

  const state = {
    page: 'home',
    device: 'phone',
    theme: 'light',
    glass: '33',
    motion: 'balanced',
    font: '100',
    bar: 'icons',
    tabs: ['home', 'courses', 'attendance', 'tasks'],
    status: 'normal',
    confirm: 'normal',
    stack: [],
  };

  const widths = { phone: 360, wide: 412, tablet: 840 };
  const fabFor = {
    home: 'i-play',
    courses: 'i-refresh',
    attendance: 'i-refresh',
    tasks: 'i-pause',
  };

  function setSeg(k, v) {
    $$(`.seg[data-k="${k}"] button`).forEach(b => b.setAttribute('aria-pressed', String(b.dataset.v === v)));
  }

  function apply() {
    html.dataset.theme = state.theme;
    html.dataset.glass = state.glass;
    html.dataset.motion = state.motion;
    html.dataset.font = state.font;
    html.dataset.device = state.device;
    $('#device').style.setProperty('--device-w', widths[state.device] + 'px');

    const tabbar = $('#tabbar');
    tabbar.classList.remove('mode-icons', 'mode-labels', 'mode-selected');
    tabbar.classList.add('glass', 'mode-' + state.bar);
    tabbar.classList.toggle('nav-hidden', state.page === 'confirm');

    // tab visibility
    $$('.tabbar .tab, .rail .tab').forEach(t => {
      t.hidden = !state.tabs.includes(t.dataset.nav);
    });

    // tabs config panel switches
    $$('[data-toggle-tab]').forEach(row => {
      const sw = $('.switch', row);
      sw.setAttribute('aria-checked', String(state.tabs.includes(row.dataset.toggleTab)));
    });
    $$('#tabChecks input').forEach(i => {
      if (i.dataset.tab === 'home') return;
      i.checked = state.tabs.includes(i.dataset.tab);
    });

    // status strips
    $$('[data-status]').forEach(el => {
      el.classList.toggle('show', el.dataset.status === state.status);
    });
    const meBadge = $('[data-role="meBadge"]');
    meBadge.style.display = state.status === 'session' ? 'grid' : 'none';

    // confirm result
    $$('.result-card').forEach(el => el.classList.toggle('show', el.dataset.result === state.confirm));
    const submit = $('#submitBtn');
    if (state.confirm === 'submitting') {
      submit.innerHTML = '<span class="spinner"></span> 提交中';
      submit.disabled = true;
    } else if (state.confirm === 'unknown') {
      submit.textContent = '重新查询';
      submit.disabled = false;
    } else if (state.confirm === 'failed') {
      submit.textContent = '返回';
      submit.disabled = false;
    } else {
      submit.textContent = '确认提交';
      submit.disabled = false;
    }

    setSeg('device', state.device);
    setSeg('theme', state.theme);
    setSeg('glass', state.glass);
    setSeg('motion', state.motion);
    setSeg('font', state.font);
    setSeg('bar', state.bar);
    setSeg('status', state.status);
    setSeg('confirm', state.confirm);

    const names = { phone: '360dp', wide: '412dp', tablet: '840dp 平板' };
    const bars = { icons: '仅图标', labels: '图标+文字', selected: '仅选中文字' };
    $('#caption').textContent = `${names[state.device]} · ${state.theme === 'dark' ? '暗色' : '亮色'} · 玻璃 ${state.glass}+ · ${bars[state.bar]}`;
  }

  function navigate(page, push = true) {
    if (page === state.page) return;
    if (push) state.stack.push(state.page);
    state.page = page;
    $$('.page').forEach(p => p.classList.toggle('active', p.dataset.page === page));
    $$('.tabbar .tab, .rail .tab').forEach(t => {
      t.setAttribute('aria-selected', String(t.dataset.nav === page));
    });
    const fab = $('#fab');
    const icon = fabFor[page];
    fab.classList.toggle('hidden', !icon);
    if (icon) {
      $('use', fab).setAttribute('href', '#' + icon);
      fab.setAttribute('aria-label', page === 'home' ? '开始学习' : page === 'tasks' ? '暂停任务' : '刷新');
    }
    const active = $(`.page[data-page="${page}"]`);
    if (active) active.scrollTop = 0;
    const navHidden = page === 'confirm';
    $('#tabbar').classList.toggle('nav-hidden', navHidden);
    $('#rail').classList.toggle('nav-hidden', navHidden);
  }

  function toast(msg) {
    const el = document.createElement('div');
    el.textContent = msg;
    el.style.cssText = 'position:fixed;left:50%;bottom:40px;transform:translateX(-50%);background:#111;color:#fff;padding:10px 16px;border-radius:12px;font-size:12px;z-index:99;opacity:.92';
    document.body.appendChild(el);
    setTimeout(() => el.remove(), 1600);
  }

  // navigation
  document.addEventListener('click', e => {
    const nav = e.target.closest('[data-nav]');
    if (nav) { navigate(nav.dataset.nav); return; }
    const back = e.target.closest('[data-back]');
    if (back) { navigate(state.stack.pop() || 'home', false); return; }
    const tabBtn = e.target.closest('[data-tab-panel]');
    if (tabBtn) {
      const wrap = tabBtn.closest('[data-tabs]');
      const pageEl = tabBtn.closest('.page');
      $$('[data-tab-panel]', wrap).forEach(b => b.setAttribute('aria-selected', String(b === tabBtn)));
      $$('[data-panel]', pageEl).forEach(p => { p.hidden = p.dataset.panel !== tabBtn.dataset.tabPanel; });
      return;
    }
    const radio = e.target.closest('[data-radio]');
    if (radio) {
      const group = radio.dataset.radio;
      $$(`[data-radio="${group}"]`).forEach(r => {
        const on = r === radio;
        r.setAttribute('aria-checked', String(on));
        $('.radio', r).setAttribute('aria-checked', String(on));
      });
      if (group === 'theme') state.theme = radio.dataset.v;
      if (group === 'glass') state.glass = radio.dataset.v;
      if (group === 'motion') state.motion = radio.dataset.v;
      if (group === 'bar') state.bar = radio.dataset.v;
      apply();
      return;
    }
    const sw = e.target.closest('[data-switch]');
    if (sw) {
      sw.setAttribute('aria-checked', String(sw.getAttribute('aria-checked') !== 'true'));
      return;
    }
    const toggle = e.target.closest('[data-toggle-tab]');
    if (toggle) {
      const id = toggle.dataset.toggleTab;
      const on = !state.tabs.includes(id);
      if (on) {
        state.tabs.push(id);
      } else {
        state.tabs = state.tabs.filter(t => t !== id);
      }
      if (state.tabs.length < 2) {
        state.tabs = ['home', id];
        toast('至少保留两个底栏项目');
      }
      if (!state.tabs.includes(state.page) && state.page !== 'me') {
        navigate('home');
      }
      apply();
      return;
    }
    const sheetOpen = e.target.closest('[data-sheet]');
    if (sheetOpen) { $('#sheet').hidden = false; return; }
    const sheetClose = e.target.closest('[data-close-sheet]');
    if (sheetClose) { $('#sheet').hidden = true; return; }
    const swatch = e.target.closest('.swatch');
    if (swatch) {
      $$('.swatch').forEach(s => s.setAttribute('aria-selected', String(s === swatch)));
      return;
    }
  });

  // devtools
  $$('.seg button').forEach(btn => {
    btn.addEventListener('click', () => {
      const k = btn.closest('.seg').dataset.k;
      const v = btn.dataset.v;
      if (k === 'page') { navigate(v); return; }
      state[k] = v;
      if (k === 'device') {
        const active = $('.page.active');
        if (active) active.scrollTop = 0;
      }
      apply();
    });
  });

  $$('#tabChecks input').forEach(input => {
    input.addEventListener('change', () => {
      const id = input.dataset.tab;
      if (id === 'home') { input.checked = true; return; }
      if (input.checked) {
        if (!state.tabs.includes(id)) state.tabs.push(id);
      } else {
        state.tabs = state.tabs.filter(t => t !== id);
      }
      if (state.tabs.length < 2) {
        state.tabs = ['home', id];
        input.checked = true;
        toast('至少保留两个底栏项目');
      }
      if (!state.tabs.includes(state.page) && state.page !== 'me') navigate('home');
      apply();
    });
  });

  // payload selector
  const payloadType = $('#payloadType');
  payloadType.addEventListener('change', () => {
    $$('.payload').forEach(p => p.classList.toggle('active', p.dataset.payload === payloadType.value));
  });

  // pattern
  $('#pattern').addEventListener('click', e => {
    const cell = e.target.closest('i');
    if (cell) cell.classList.toggle('on');
  });

  // submit
  $('#submitBtn').addEventListener('click', () => {
    if (state.confirm === 'failed') {
      navigate(state.stack.pop() || 'attendance', false);
      return;
    }
    if (state.confirm === 'unknown') {
      state.confirm = 'normal';
      apply();
      toast('已重新查询：上游返回未签到');
      return;
    }
    state.confirm = 'submitting';
    apply();
    setTimeout(() => {
      if (state.confirm === 'submitting') {
        state.confirm = 'unknown';
        apply();
      }
    }, 1800);
  });

  // update check
  $('#checkUpdate').addEventListener('click', () => {
    $('#updateResult').hidden = false;
    toast('校验通过，可安装');
  });

  $('#railToggle').addEventListener('click', () => {
    html.dataset.rail = html.dataset.rail === 'expanded' ? 'collapsed' : 'expanded';
  });

  html.dataset.rail = 'collapsed';
  apply();
})();
