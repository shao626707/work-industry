/* 仓储管理系统前端脚本：单页应用，按角色渲染菜单与功能区 */
const API = '/api/v1';
const TOKEN = localStorage.getItem('wms_token');
const USER = JSON.parse(localStorage.getItem('wms_user') || '{}');
if (!TOKEN) location.href = '/login.html';

const MENUS = [
  { key: 'dashboard', name: '首页看板', ico: '▤' },
  { key: 'master', name: '商品与库位', ico: '▦' },
  { key: 'inbound', name: '入库作业', ico: '↘' },
  { key: 'outbound', name: '出库作业', ico: '↗' },
  { key: 'stock', name: '库存与盘点', ico: '▩' },
  { key: 'task', name: '作业任务', ico: '☰' },
  { key: 'report', name: '报表中心', ico: '◫' },
  { key: 'admin', name: '系统管理', ico: '⚙' }
];

const STATUS = {
  DRAFT: ['草稿', 'gray'], RECEIVED: ['已收货', 'orange'], POSTED: ['已过账', 'green'],
  CANCELLED: ['已取消', 'gray'], ALLOCATED: ['已分配', 'blue'], PICKED: ['已拣货', 'blue'],
  CHECKED: ['已复核', 'blue'], SHIPPED: ['已发货', 'green'], PENDING: ['待派工', 'orange'],
  ASSIGNED: ['已派工', 'blue'], DONE: ['已完成', 'green'], OPEN: ['待录入', 'orange'],
  COUNTING: ['录入中', 'blue'], CONFIRMED: ['已确认', 'green']
};
const TYPE_TEXT = { PUTAWAY: '上架', PICK: '拣货', MOVE: '移位', COUNT: '盘点' };
const ORDER_TYPE = { PURCHASE: '采购入库', INIT: '期初入库', RETURN: '退货入库', SALE: '销售出库', USE: '领用出库' };
const TXN_TEXT = { INBOUND: '入库', OUTBOUND: '出库', MOVE: '移位', ADJUST: '调整' };

const content = document.getElementById('content');
const state = { page: 'dashboard' };

/* ---------------- 基础工具 ---------------- */
async function api(path, options = {}) {
  const opt = Object.assign({ headers: {} }, options);
  opt.headers['Authorization'] = 'Bearer ' + TOKEN;
  if (opt.body && typeof opt.body !== 'string') {
    opt.headers['Content-Type'] = 'application/json';
    opt.body = JSON.stringify(opt.body);
  }
  const resp = await fetch(API + path, opt);
  let json;
  try {
    json = await resp.json();
  } catch (e) {
    throw new Error('服务响应异常（HTTP ' + resp.status + '）');
  }
  if (json.code === 2001) {
    localStorage.removeItem('wms_token');
    location.href = '/login.html';
    throw new Error(json.message);
  }
  if (json.code !== 0) throw new Error(json.message || '操作失败');
  return json.data;
}

function toast(msg, type = '') {
  const box = document.getElementById('toast');
  const item = document.createElement('div');
  item.className = 'toast-item ' + type;
  item.textContent = msg;
  box.appendChild(item);
  setTimeout(() => item.remove(), 2600);
}

function fail(e) {
  toast(e.message || '操作失败', 'err');
}

const num = v => (v === null || v === undefined || v === '') ? 0 : Number(v);
const badge = s => {
  const [text, color] = STATUS[s] || [s, 'gray'];
  return `<span class="badge ${color}">${text}</span>`;
};
const requestId = () => 'REQ' + Date.now() + Math.random().toString(16).slice(2, 8);
const esc = s => String(s === null || s === undefined ? '' : s)
  .replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;').replace(/"/g, '&quot;');

function modal({ title, body, footer, wide }) {
  const root = document.getElementById('modalRoot');
  root.innerHTML = `<div class="mask"><div class="modal ${wide ? 'wide' : ''}">
      <header><span>${title}</span><span class="close" data-close>×</span></header>
      <div class="body">${body}</div>
      ${footer ? `<footer>${footer}</footer>` : ''}
    </div></div>`;
  root.querySelector('[data-close]').onclick = closeModal;
  root.querySelector('.mask').onclick = e => {
    if (e.target.classList.contains('mask')) closeModal();
  };
  return root;
}
function closeModal() {
  document.getElementById('modalRoot').innerHTML = '';
}

/* ---------------- 框架 ---------------- */
function buildMenu() {
  const allowed = USER.menus || ['dashboard'];
  document.getElementById('menu').innerHTML = MENUS
    .filter(m => allowed.includes(m.key))
    .map(m => `<a data-page="${m.key}"><span class="ico">${m.ico}</span>${m.name}</a>`).join('');
  document.querySelectorAll('.menu a').forEach(a => {
    a.onclick = () => navigate(a.dataset.page);
  });
  document.getElementById('userName').textContent = USER.realName || USER.username || '';
  document.getElementById('avatar').textContent = (USER.realName || 'U').slice(0, 1);
  document.getElementById('roleText').textContent = (USER.roles || []).map(r => ({
    ROLE_ADMIN: '系统管理员', ROLE_SUPERVISOR: '仓库主管', ROLE_RECEIVER: '收货员', ROLE_PICKER: '作业员'
  }[r] || r)).join(' / ');
  document.getElementById('logoutBtn').onclick = () => {
    localStorage.removeItem('wms_token');
    localStorage.removeItem('wms_user');
    location.href = '/login.html';
  };
}

const PAGES = {
  dashboard: { name: '首页看板', render: pageDashboard },
  master: { name: '商品与库位', render: pageMaster },
  inbound: { name: '入库作业', render: pageInbound },
  outbound: { name: '出库作业', render: pageOutbound },
  stock: { name: '库存与盘点', render: pageStock },
  task: { name: '作业任务', render: pageTask },
  report: { name: '报表中心', render: pageReport },
  admin: { name: '系统管理', render: pageAdmin }
};

async function navigate(page) {
  state.page = page;
  document.querySelectorAll('.menu a').forEach(a => a.classList.toggle('active', a.dataset.page === page));
  document.getElementById('pageTitle').textContent = PAGES[page].name;
  content.innerHTML = '<div class="card"><div class="empty">数据加载中…</div></div>';
  try {
    await PAGES[page].render();
  } catch (e) {
    content.innerHTML = `<div class="card"><div class="empty">${esc(e.message)}</div></div>`;
  }
}

/* ---------------- 首页看板 ---------------- */
async function pageDashboard() {
  const d = await api('/reports/dashboard');
  const max = Math.max(1, ...d.trend.map(t => Math.max(num(t.inQty), num(t.outQty))));
  const chart = d.trend.map(t => `
    <div class="chart-col">
      <div class="chart-bars">
        <i class="in" style="height:${Math.round(num(t.inQty) / max * 150)}px" title="入库 ${num(t.inQty)}"></i>
        <i class="out" style="height:${Math.round(num(t.outQty) / max * 150)}px" title="出库 ${num(t.outQty)}"></i>
      </div>
      <div class="chart-label">${t.day}</div>
    </div>`).join('');

  content.innerHTML = `
  <div class="stat-grid">
    <div class="stat"><div class="label">商品 SKU 数</div><div class="value">${num(d.skuCount)}<span class="unit">个</span></div></div>
    <div class="stat"><div class="label">库存总量</div><div class="value">${num(d.stockQty)}<span class="unit">件</span></div></div>
    <div class="stat ok"><div class="label">今日入库 / 出库</div><div class="value">${num(d.todayInbound)}<span class="unit">/ ${num(d.todayOutbound)} 件</span></div></div>
    <div class="stat warn"><div class="label">库存预警商品</div><div class="value">${num(d.warnCount)}<span class="unit">个</span></div></div>
  </div>
  <div class="split">
    <div class="card">
      <h3>近 7 日出入库趋势
        <span class="legend"><span><i style="background:#2b6de5"></i>入库</span><span><i style="background:#7ea9f4"></i>出库</span></span>
      </h3>
      <div class="chart-wrap">${chart}</div>
    </div>
    <div class="card">
      <h3>库存预警 <span class="tip">库存低于安全库存</span></h3>
      <table class="grid">
        <thead><tr><th>商品</th><th class="num">当前</th><th class="num">安全库存</th></tr></thead>
        <tbody>${d.warnings.length ? d.warnings.map(w => `
          <tr><td>${esc(w.sku_name)}</td><td class="num">${num(w.qty)}</td>
          <td class="num" style="color:#b45309">${num(w.safety_stock)}</td></tr>`).join('')
          : '<tr><td colspan="3" class="empty">暂无预警</td></tr>'}</tbody>
      </table>
    </div>
  </div>
  <div class="split">
    <div class="card">
      <h3>最近单据</h3>
      <table class="grid">
        <thead><tr><th>单号</th><th>类型</th><th>往来单位</th><th>状态</th><th>创建时间</th></tr></thead>
        <tbody>${d.recentOrders.map(o => `<tr>
          <td>${esc(o.order_no)}</td><td>${o.biz_type}</td><td>${esc(o.partner_name || '—')}</td>
          <td>${badge(o.status)}</td><td>${esc(o.created_at)}</td></tr>`).join('')}</tbody>
      </table>
    </div>
    <div class="card">
      <h3>库存 TOP5</h3>
      <table class="grid">
        <thead><tr><th>商品</th><th class="num">库存数量</th></tr></thead>
        <tbody>${d.topStock.map(s => `<tr><td>${esc(s.sku_name)}</td>
          <td class="num">${num(s.qty)}</td></tr>`).join('')}</tbody>
      </table>
      <div class="hint">待办：入库 ${num(d.pendingInbound)} 单 · 出库 ${num(d.pendingOutbound)} 单 · 作业任务 ${num(d.pendingTask)} 条</div>
    </div>
  </div>`;
}

/* ---------------- 商品与库位 ---------------- */
let masterTab = 'sku';
async function pageMaster() {
  const tabs = `<div class="tabs">
      <button data-tab="sku" class="${masterTab === 'sku' ? 'active' : ''}">商品档案</button>
      <button data-tab="loc" class="${masterTab === 'loc' ? 'active' : ''}">库位结构</button>
    </div>`;
  content.innerHTML = tabs + '<div id="masterBody"></div>';
  content.querySelectorAll('.tabs button').forEach(b => {
    b.onclick = () => { masterTab = b.dataset.tab; pageMaster(); };
  });
  if (masterTab === 'sku') await renderSku(); else await renderLocation();
}

async function renderSku(keyword = '') {
  const list = await api('/skus?keyword=' + encodeURIComponent(keyword));
  const box = document.getElementById('masterBody');
  box.innerHTML = `
    <div class="card">
      <h3>商品档案 <span class="tip">共 ${list.length} 个 SKU</span></h3>
      <div class="toolbar">
        <input class="field" id="skuKw" placeholder="按编码或名称搜索" value="${esc(keyword)}" style="width:220px">
        <button class="btn" id="skuSearch">查询</button>
        <div class="grow"></div>
        <button class="btn primary" id="skuAdd">＋ 新增商品</button>
      </div>
      <table class="grid">
        <thead><tr><th>SKU 编码</th><th>商品名称</th><th>规格</th><th>品类</th><th>单位</th>
          <th class="num">安全库存</th><th class="num">当前库存</th><th>状态</th></tr></thead>
        <tbody>${list.map(s => `<tr>
          <td>${esc(s.sku_code)}</td><td>${esc(s.name)}</td><td>${esc(s.spec)}</td>
          <td>${esc(s.category)}</td><td>${esc(s.unit)}</td>
          <td class="num">${num(s.safety_stock)}</td>
          <td class="num">${num(s.total_qty)}</td>
          <td>${num(s.total_qty) < num(s.safety_stock)
      ? '<span class="badge orange">低于安全库存</span>' : '<span class="badge green">正常</span>'}</td>
        </tr>`).join('')}</tbody>
      </table>
    </div>`;
  document.getElementById('skuSearch').onclick = () =>
    renderSku(document.getElementById('skuKw').value.trim());
  document.getElementById('skuKw').onkeydown = e => { if (e.key === 'Enter') document.getElementById('skuSearch').click(); };
  document.getElementById('skuAdd').onclick = () => {
    modal({
      title: '新增商品 SKU',
      body: `<div class="form-row">
          <div class="item"><label>SKU 编码</label><input class="field" id="f_code" placeholder="如 SKU6001"></div>
          <div class="item"><label>商品名称</label><input class="field" id="f_name" placeholder="如 无线鼠标"></div>
        </div>
        <div class="form-row">
          <div class="item"><label>规格</label><input class="field" id="f_spec"></div>
          <div class="item"><label>品类</label><input class="field" id="f_cat" placeholder="如 电子配件"></div>
        </div>
        <div class="form-row">
          <div class="item"><label>计量单位</label><input class="field" id="f_unit" value="个"></div>
          <div class="item"><label>安全库存</label><input class="field" id="f_safety" type="number" value="10"></div>
          <div class="item"><label>保质期（天，0 表示不管效期）</label><input class="field" id="f_life" type="number" value="0"></div>
        </div>`,
      footer: `<button class="btn" data-close2>取消</button><button class="btn primary" id="f_save">保存</button>`
    });
    document.querySelector('[data-close2]').onclick = closeModal;
    document.getElementById('f_save').onclick = async () => {
      try {
        await api('/skus', {
          method: 'POST', body: {
            skuCode: document.getElementById('f_code').value.trim(),
            name: document.getElementById('f_name').value.trim(),
            spec: document.getElementById('f_spec').value.trim(),
            category: document.getElementById('f_cat').value.trim(),
            unit: document.getElementById('f_unit').value.trim(),
            safetyStock: Number(document.getElementById('f_safety').value || 0),
            shelfLifeDays: Number(document.getElementById('f_life').value || 0)
          }
        });
        closeModal();
        toast('商品已新增', 'ok');
        renderSku();
      } catch (e) { fail(e); }
    };
  };
}

async function renderLocation() {
  const tree = await api('/warehouses');
  const wh = tree[0];
  const box = document.getElementById('masterBody');
  box.innerHTML = `<div class="card">
      <h3>${esc(wh.name)}（${esc(wh.code)}）<span class="tip">${esc(wh.address)}</span></h3>
      <table class="grid">
        <thead><tr><th>库区</th><th>库位编码</th><th>容量</th><th class="num">已占用</th><th>占用率</th></tr></thead>
        <tbody>${wh.zones.map(z => z.locations.map((l, i) => {
    const rate = Math.round(num(l.used_qty) / (num(l.capacity) || 1) * 100);
    return `<tr>
            ${i === 0 ? `<td rowspan="${z.locations.length}"><b>${esc(z.code)} ${esc(z.name)}</b><br>
              <span class="badge blue">${z.zone_type === 'STORAGE' ? '存储区' : z.zone_type === 'PICK' ? '拣选区' : '暂存区'}</span>
              <div class="hint">优先级 ${z.priority}</div></td>` : ''}
            <td>${esc(l.code)}</td><td class="num">${num(l.capacity)}</td>
            <td class="num">${num(l.used_qty)}</td>
            <td><div class="bar ${rate > 80 ? 'high' : ''}"><i style="width:${Math.min(rate, 100)}%"></i></div>
                <span class="hint">${rate}%</span></td></tr>`;
  }).join('')).join('')}</tbody>
      </table>
    </div>`;
}

/* ---------------- 入库作业 ---------------- */
let inboundFilter = '';
async function pageInbound() {
  const list = await api('/inbound-orders' + (inboundFilter ? '?status=' + inboundFilter : ''));
  content.innerHTML = `
    <div class="card">
      <h3>入库单 <span class="tip">共 ${list.length} 张</span></h3>
      <div class="toolbar">
        <select class="field" id="inFilter">
          <option value="">全部状态</option>
          ${['DRAFT', 'RECEIVED', 'POSTED', 'CANCELLED'].map(s =>
    `<option value="${s}" ${inboundFilter === s ? 'selected' : ''}>${STATUS[s][0]}</option>`).join('')}
        </select>
        <div class="grow"></div>
        <button class="btn primary" id="inAdd">＋ 创建入库单</button>
      </div>
      <table class="grid">
        <thead><tr><th>入库单号</th><th>单据类型</th><th>供应商</th><th>状态</th>
          <th class="num">明细行</th><th class="num">实收数量</th><th>制单人</th><th>创建时间</th><th>操作</th></tr></thead>
        <tbody>${list.map(o => `<tr>
          <td>${esc(o.order_no)}</td><td>${ORDER_TYPE[o.order_type] || o.order_type}</td>
          <td>${esc(o.partner_name || '—')}</td><td>${badge(o.status)}</td>
          <td class="num">${num(o.item_count)}</td><td class="num">${num(o.total_qty)}</td>
          <td>${esc(o.creator)}</td><td>${esc(o.created_at)}</td>
          <td><button class="btn sm" data-detail="${o.id}">查看处理</button></td></tr>`).join('')}</tbody>
      </table>
    </div>`;
  document.getElementById('inFilter').onchange = e => { inboundFilter = e.target.value; pageInbound(); };
  document.getElementById('inAdd').onclick = inboundCreateModal;
  content.querySelectorAll('[data-detail]').forEach(b => {
    b.onclick = () => inboundDetail(b.dataset.detail);
  });
}

async function inboundCreateModal() {
  const skus = await api('/skus');
  const partners = await api('/partners?type=SUPPLIER');
  modal({
    title: '创建入库单',
    wide: true,
    body: `<div class="form-row">
        <div class="item"><label>供应商</label>
          <select class="field" id="n_partner">${partners.map(p => `<option value="${p.id}">${esc(p.name)}</option>`).join('')}</select></div>
        <div class="item"><label>单据类型</label>
          <select class="field" id="n_type"><option value="PURCHASE">采购入库</option><option value="RETURN">退货入库</option></select></div>
        <div class="item"><label>预计到货时间</label><input class="field" id="n_time" value="${new Date().toISOString().slice(0, 10)} 10:00:00"></div>
      </div>
      <div class="divider"></div>
      <div class="toolbar"><b>商品明细</b><div class="grow"></div>
        <select class="field" id="n_sku">${skus.map(s => `<option value="${s.id}">${esc(s.sku_code)} ${esc(s.name)}</option>`).join('')}</select>
        <input class="field" id="n_qty" type="number" value="10" style="width:90px">
        <button class="btn" id="n_addLine">添加行</button>
      </div>
      <table class="grid" id="n_lines">
        <thead><tr><th>商品</th><th class="num">计划数量</th><th>操作</th></tr></thead><tbody></tbody>
      </table>`,
    footer: `<button class="btn" data-close2>取消</button><button class="btn primary" id="n_save">提交单据</button>`
  });
  const lines = [];
  const tbody = document.querySelector('#n_lines tbody');
  const redraw = () => {
    tbody.innerHTML = lines.length ? lines.map((l, i) => `<tr>
      <td>${esc(l.code)} ${esc(l.name)}</td><td class="num">${l.qty}</td>
      <td><button class="btn sm danger" data-del="${i}">删除</button></td></tr>`).join('')
      : '<tr><td colspan="3" class="empty">请添加商品明细</td></tr>';
    tbody.querySelectorAll('[data-del]').forEach(b => {
      b.onclick = () => { lines.splice(Number(b.dataset.del), 1); redraw(); };
    });
  };
  redraw();
  document.getElementById('n_addLine').onclick = () => {
    const skuId = document.getElementById('n_sku').value;
    const opt = document.getElementById('n_sku').selectedOptions[0];
    const qty = Number(document.getElementById('n_qty').value || 0);
    if (qty <= 0) return toast('计划数量必须大于 0', 'err');
    lines.push({ skuId: Number(skuId), qty, code: opt.textContent.split(' ')[0], name: opt.textContent.split(' ').slice(1).join(' ') });
    redraw();
  };
  document.querySelector('[data-close2]').onclick = closeModal;
  document.getElementById('n_save').onclick = async () => {
    if (!lines.length) return toast('请至少添加一行明细', 'err');
    try {
      const r = await api('/inbound-orders', {
        method: 'POST',
        body: {
          partnerId: Number(document.getElementById('n_partner').value),
          orderType: document.getElementById('n_type').value,
          expectArriveTime: document.getElementById('n_time').value,
          items: lines.map(l => ({ skuId: l.skuId, planQty: l.qty }))
        }
      });
      closeModal();
      toast('入库单 ' + r.orderNo + ' 已创建', 'ok');
      pageInbound();
    } catch (e) { fail(e); }
  };
}

async function inboundDetail(id) {
  const o = await api('/inbound-orders/' + id);
  const canReceive = o.status === 'DRAFT';
  const canPutaway = o.status === 'RECEIVED';
  const canCancel = ['DRAFT', 'RECEIVED'].includes(o.status);
  modal({
    title: '入库单 ' + esc(o.order_no),
    wide: true,
    body: `<div class="detail-grid">
        <div><div class="k">单据状态</div>${badge(o.status)}</div>
        <div><div class="k">单据类型</div>${ORDER_TYPE[o.order_type] || o.order_type}</div>
        <div><div class="k">供应商</div>${esc(o.partner_name || '—')}</div>
        <div><div class="k">制单人</div>${esc(o.creator)}</div>
        <div><div class="k">创建时间</div>${esc(o.created_at)}</div>
        <div><div class="k">预计到货</div>${esc(o.expect_arrive_time || '—')}</div>
      </div>
      <table class="grid">
        <thead><tr><th>行号</th><th>商品</th><th class="num">计划数量</th><th class="num">实收数量</th>
          <th>批次号</th><th>上架库位</th><th>行状态</th></tr></thead>
        <tbody>${o.items.map(i => `<tr>
          <td>${i.line_no}</td><td>${esc(i.sku_code)} ${esc(i.sku_name)}</td>
          <td class="num">${num(i.plan_qty)}</td><td class="num">${num(i.actual_qty)}</td>
          <td>${esc(i.batch_no || '—')}</td><td>${esc(i.location_code || '—')}</td>
          <td>${i.item_status === 'DONE' ? '<span class="badge green">已完成</span>' : '<span class="badge gray">待作业</span>'}</td>
        </tr>`).join('')}</tbody>
      </table>
      <div id="sugBox"></div>`,
    footer: `${canCancel ? '<button class="btn danger" id="btnCancel">撤销单据</button>' : ''}
      ${canReceive ? '<button class="btn primary" id="btnReceive">收货登记</button>' : ''}
      ${canPutaway ? '<button class="btn" id="btnSuggest">推荐上架库位</button><button class="btn primary" id="btnPutaway">上架过账</button>' : ''}
      <button class="btn" data-close2>关闭</button>`
  });
  document.querySelector('[data-close2]').onclick = closeModal;
  if (canCancel) {
    document.getElementById('btnCancel').onclick = async () => {
      try {
        await api(`/inbound-orders/${id}/cancel`, { method: 'POST', body: { requestId: requestId() } });
        closeModal(); toast('单据已撤销', 'ok'); pageInbound();
      } catch (e) { fail(e); }
    };
  }
  if (canReceive) {
    document.getElementById('btnReceive').onclick = () => {
      modal({
        title: '收货登记 · ' + esc(o.order_no),
        wide: true,
        body: `<div class="hint">填写实收数量（不得超过计划数量），批次号留空则自动按 B+日期 生成。</div>
          <table class="grid"><thead><tr><th>商品</th><th class="num">计划数量</th><th>实收数量</th><th>批次号</th></tr></thead>
          <tbody>${o.items.map(i => `<tr>
            <td>${esc(i.sku_code)} ${esc(i.sku_name)}</td><td class="num">${num(i.plan_qty)}</td>
            <td><input class="field" data-act="${i.id}" type="number" value="${num(i.plan_qty)}" style="width:90px"></td>
            <td><input class="field" data-batch="${i.id}" placeholder="自动生成" style="width:130px"></td></tr>`).join('')}</tbody></table>`,
        footer: `<button class="btn" data-close3>取消</button><button class="btn primary" id="doReceive">确认收货</button>`
      });
      document.querySelector('[data-close3]').onclick = closeModal;
      document.getElementById('doReceive').onclick = async () => {
        const items = [...document.querySelectorAll('[data-act]')].map(inp => ({
          itemId: Number(inp.dataset.act),
          actualQty: Number(inp.value || 0),
          batchNo: document.querySelector(`[data-batch="${inp.dataset.act}"]`).value.trim()
        }));
        try {
          const r = await api(`/inbound-orders/${id}/receipts`, { method: 'POST', body: { items } });
          closeModal();
          toast(`收货完成，生成 ${r.taskCount} 条上架任务`, 'ok');
          inboundDetail(id);
        } catch (e) { fail(e); }
      };
    };
  }
  if (canPutaway) {
    document.getElementById('btnSuggest').onclick = async () => {
      try {
        const sug = await api(`/inbound-orders/${id}/putaway-suggestion`);
        document.getElementById('sugBox').innerHTML = `<div class="divider"></div>
          <h3>上架库位推荐</h3>
          <table class="grid"><thead><tr><th>商品</th><th class="num">数量</th><th>批次</th><th>推荐库位</th><th>推荐理由</th></tr></thead>
          <tbody>${sug.map(s => `<tr><td>${esc(s.skuCode)} ${esc(s.skuName)}</td>
            <td class="num">${num(s.qty)}</td><td>${esc(s.batchNo)}</td>
            <td><b>${esc(s.locationCode)}</b></td><td>${esc(s.reason)}</td></tr>`).join('')}</tbody></table>`;
      } catch (e) { fail(e); }
    };
    document.getElementById('btnPutaway').onclick = async () => {
      try {
        const sug = await api(`/inbound-orders/${id}/putaway-suggestion`);
        const r = await api(`/inbound-orders/${id}/putaway`, {
          method: 'POST',
          body: {
            requestId: requestId(),
            items: sug.map(s => ({ itemId: s.itemId, locationId: s.locationId }))
          }
        });
        toast(`上架过账成功，写入 ${r.postedLines.length} 条入库流水`, 'ok');
        inboundDetail(id);
        pageInbound();
      } catch (e) { fail(e); }
    };
  }
}

/* ---------------- 出库作业 ---------------- */
let outboundFilter = '';
async function pageOutbound() {
  const list = await api('/outbound-orders' + (outboundFilter ? '?status=' + outboundFilter : ''));
  content.innerHTML = `
    <div class="card">
      <h3>出库单 <span class="tip">共 ${list.length} 张</span></h3>
      <div class="toolbar">
        <select class="field" id="outFilter">
          <option value="">全部状态</option>
          ${['DRAFT', 'ALLOCATED', 'PICKED', 'CHECKED', 'SHIPPED', 'CANCELLED'].map(s =>
    `<option value="${s}" ${outboundFilter === s ? 'selected' : ''}>${STATUS[s][0]}</option>`).join('')}
        </select>
        <div class="grow"></div>
        <button class="btn primary" id="outAdd">＋ 创建出库单</button>
      </div>
      <table class="grid">
        <thead><tr><th>出库单号</th><th>单据类型</th><th>客户</th><th>状态</th>
          <th class="num">明细行</th><th class="num">计划数量</th><th>制单人</th><th>创建时间</th><th>操作</th></tr></thead>
        <tbody>${list.map(o => `<tr>
          <td>${esc(o.order_no)}</td><td>${ORDER_TYPE[o.order_type] || o.order_type}</td>
          <td>${esc(o.partner_name || '—')}</td><td>${badge(o.status)}</td>
          <td class="num">${num(o.item_count)}</td><td class="num">${num(o.plan_qty)}</td>
          <td>${esc(o.creator)}</td><td>${esc(o.created_at)}</td>
          <td><button class="btn sm" data-detail="${o.id}">查看处理</button></td></tr>`).join('')}</tbody>
      </table>
    </div>`;
  document.getElementById('outFilter').onchange = e => { outboundFilter = e.target.value; pageOutbound(); };
  document.getElementById('outAdd').onclick = outboundCreateModal;
  content.querySelectorAll('[data-detail]').forEach(b => {
    b.onclick = () => outboundDetail(b.dataset.detail);
  });
}

async function outboundCreateModal() {
  const skus = await api('/skus');
  const customers = await api('/partners?type=CUSTOMER');
  modal({
    title: '创建出库单',
    wide: true,
    body: `<div class="form-row">
        <div class="item"><label>客户</label>
          <select class="field" id="o_partner">${customers.map(p => `<option value="${p.id}">${esc(p.name)}</option>`).join('')}</select></div>
        <div class="item"><label>单据类型</label>
          <select class="field" id="o_type"><option value="SALE">销售出库</option><option value="USE">领用出库</option></select></div>
        <div class="item"><label>要求发货时间</label><input class="field" id="o_time" value="${new Date().toISOString().slice(0, 10)} 18:00:00"></div>
      </div>
      <div class="divider"></div>
      <div class="toolbar"><b>商品明细</b><div class="grow"></div>
        <select class="field" id="o_sku">${skus.map(s => `<option value="${s.id}">${esc(s.sku_code)} ${esc(s.name)}（库存 ${num(s.total_qty)}）</option>`).join('')}</select>
        <input class="field" id="o_qty" type="number" value="5" style="width:90px">
        <button class="btn" id="o_addLine">添加行</button>
      </div>
      <table class="grid" id="o_lines">
        <thead><tr><th>商品</th><th class="num">出库数量</th><th>操作</th></tr></thead><tbody></tbody>
      </table>`,
    footer: `<button class="btn" data-close2>取消</button><button class="btn primary" id="o_save">提交单据</button>`
  });
  const lines = [];
  const tbody = document.querySelector('#o_lines tbody');
  const redraw = () => {
    tbody.innerHTML = lines.length ? lines.map((l, i) => `<tr>
      <td>${esc(l.label)}</td><td class="num">${l.qty}</td>
      <td><button class="btn sm danger" data-del="${i}">删除</button></td></tr>`).join('')
      : '<tr><td colspan="3" class="empty">请添加商品明细</td></tr>';
    tbody.querySelectorAll('[data-del]').forEach(b => {
      b.onclick = () => { lines.splice(Number(b.dataset.del), 1); redraw(); };
    });
  };
  redraw();
  document.getElementById('o_addLine').onclick = () => {
    const sel = document.getElementById('o_sku');
    const qty = Number(document.getElementById('o_qty').value || 0);
    if (qty <= 0) return toast('出库数量必须大于 0', 'err');
    lines.push({ skuId: Number(sel.value), qty, label: sel.selectedOptions[0].textContent });
    redraw();
  };
  document.querySelector('[data-close2]').onclick = closeModal;
  document.getElementById('o_save').onclick = async () => {
    if (!lines.length) return toast('请至少添加一行明细', 'err');
    try {
      const r = await api('/outbound-orders', {
        method: 'POST',
        body: {
          partnerId: Number(document.getElementById('o_partner').value),
          orderType: document.getElementById('o_type').value,
          requireShipTime: document.getElementById('o_time').value,
          items: lines.map(l => ({ skuId: l.skuId, planQty: l.qty }))
        }
      });
      closeModal();
      toast('出库单 ' + r.orderNo + ' 已创建', 'ok');
      pageOutbound();
    } catch (e) { fail(e); }
  };
}

async function outboundDetail(id) {
  const o = await api('/outbound-orders/' + id);
  const tasks = o.tasks || [];
  const taskRows = tasks.map(t => `<tr>
      <td>${esc(t.task_no)}</td><td>${TYPE_TEXT[t.task_type] || t.task_type}</td>
      <td>${esc(t.sku_code)}</td><td>${esc(t.batch_no || '—')}</td>
      <td>${esc(t.from_location_code || '—')}</td><td class="num">${num(t.qty)}</td>
      <td>${badge(t.status)}</td><td>${esc(t.assignee || '—')}</td>
      <td>${t.status !== 'DONE' && t.status !== 'CANCELLED'
      ? `<button class="btn sm primary" data-pick="${t.id}">拣货确认</button>` : '—'}</td></tr>`).join('');

  modal({
    title: '出库单 ' + esc(o.order_no),
    wide: true,
    body: `<div class="detail-grid">
        <div><div class="k">单据状态</div>${badge(o.status)}</div>
        <div><div class="k">单据类型</div>${ORDER_TYPE[o.order_type] || o.order_type}</div>
        <div><div class="k">客户</div>${esc(o.partner_name || '—')}</div>
        <div><div class="k">制单人</div>${esc(o.creator)}</div>
        <div><div class="k">创建时间</div>${esc(o.created_at)}</div>
        <div><div class="k">要求发货</div>${esc(o.require_ship_time || '—')}</div>
      </div>
      <table class="grid">
        <thead><tr><th>行号</th><th>商品</th><th class="num">计划数量</th><th class="num">实发数量</th>
          <th>批次</th><th>源库位</th><th>行状态</th></tr></thead>
        <tbody>${o.items.map(i => `<tr><td>${i.line_no}</td>
          <td>${esc(i.sku_code)} ${esc(i.sku_name)}</td><td class="num">${num(i.plan_qty)}</td>
          <td class="num">${num(i.actual_qty)}</td><td>${esc(i.batch_no || '—')}</td>
          <td>${esc(i.location_code || '—')}</td>
          <td>${i.item_status === 'DONE' ? '<span class="badge green">已完成</span>' : '<span class="badge gray">待作业</span>'}</td>
        </tr>`).join('')}</tbody>
      </table>
      <div class="divider"></div>
      <h3>拣货任务</h3>
      <table class="grid">
        <thead><tr><th>任务号</th><th>类型</th><th>商品</th><th>批次</th><th>源库位</th>
          <th class="num">数量</th><th>状态</th><th>执行人</th><th>操作</th></tr></thead>
        <tbody>${taskRows || '<tr><td colspan="9" class="empty">尚未生成拣货任务</td></tr>'}</tbody>
      </table>`,
    footer: `${['DRAFT', 'ALLOCATED', 'PICKED'].includes(o.status) ? '<button class="btn danger" id="btnCancel">撤销单据</button>' : ''}
      ${o.status === 'DRAFT' ? '<button class="btn primary" id="btnWave">生成波次</button>' : ''}
      ${o.status === 'PICKED' ? '<button class="btn primary" id="btnCheck">复核打包</button>' : ''}
      ${o.status === 'CHECKED' ? '<button class="btn primary" id="btnShip">发货交接</button>' : ''}
      <button class="btn" data-close2>关闭</button>`
  });
  document.querySelector('[data-close2]').onclick = closeModal;
  const cancelBtn = document.getElementById('btnCancel');
  if (cancelBtn) cancelBtn.onclick = async () => {
    try {
      await api(`/outbound-orders/${id}/cancel`, { method: 'POST', body: { requestId: requestId() } });
      closeModal(); toast('出库单已撤销', 'ok'); pageOutbound();
    } catch (e) { fail(e); }
  };
  const waveBtn = document.getElementById('btnWave');
  if (waveBtn) waveBtn.onclick = async () => {
    try {
      const r = await api(`/outbound-orders/${id}/waves`, { method: 'POST', body: { requestId: requestId() } });
      toast(`波次生成成功，按 FIFO 生成 ${r.taskCount} 条拣货任务`, 'ok');
      outboundDetail(id);
    } catch (e) { fail(e); }
  };
  document.querySelectorAll('[data-pick]').forEach(b => {
    b.onclick = async () => {
      try {
        const r = await api(`/tasks/${b.dataset.pick}/pick-confirm`, {
          method: 'POST', body: { requestId: requestId() }
        });
        toast(`拣货确认成功，扣减库存 ${r.qty} 件`, 'ok');
        outboundDetail(id);
        pageOutbound();
      } catch (e) { fail(e); }
    };
  });
  const checkBtn = document.getElementById('btnCheck');
  if (checkBtn) checkBtn.onclick = async () => {
    try {
      await api(`/outbound-orders/${id}/check`, { method: 'POST', body: {} });
      toast('复核打包完成', 'ok'); outboundDetail(id); pageOutbound();
    } catch (e) { fail(e); }
  };
  const shipBtn = document.getElementById('btnShip');
  if (shipBtn) shipBtn.onclick = async () => {
    try {
      await api(`/outbound-orders/${id}/ship`, { method: 'POST', body: {} });
      toast('发货交接完成', 'ok'); outboundDetail(id); pageOutbound();
    } catch (e) { fail(e); }
  };
}

/* ---------------- 库存与盘点 ---------------- */
let stockTab = 'list';
async function pageStock() {
  content.innerHTML = `<div class="tabs">
      <button data-tab="list" class="${stockTab === 'list' ? 'active' : ''}">库存查询</button>
      <button data-tab="txn" class="${stockTab === 'txn' ? 'active' : ''}">库存流水</button>
      <button data-tab="take" class="${stockTab === 'take' ? 'active' : ''}">盘点作业</button>
    </div><div id="stockBody"></div>`;
  content.querySelectorAll('.tabs button').forEach(b => {
    b.onclick = () => { stockTab = b.dataset.tab; pageStock(); };
  });
  if (stockTab === 'list') await renderStockList();
  else if (stockTab === 'txn') await renderTxn();
  else await renderStocktake();
}

async function renderStockList(keyword = '', belowSafety = false) {
  const list = await api(`/stocks?keyword=${encodeURIComponent(keyword)}&belowSafety=${belowSafety}`);
  const total = list.reduce((s, r) => s + num(r.qty), 0);
  const box = document.getElementById('stockBody');
  box.innerHTML = `<div class="card">
      <h3>库存台账 <span class="tip">共 ${list.length} 条库存记录，合计 ${total} 件</span></h3>
      <div class="toolbar">
        <input class="field" id="stKw" placeholder="按商品编码 / 名称 / 批次搜索" value="${esc(keyword)}" style="width:250px">
        <button class="btn" id="stSearch">查询</button>
        <label class="hint"><input type="checkbox" id="stBelow" ${belowSafety ? 'checked' : ''}> 只看低于安全库存</label>
      </div>
      <table class="grid">
        <thead><tr><th>商品编码</th><th>商品名称</th><th>库区</th><th>库位</th><th>批次</th>
          <th class="num">数量</th><th class="num">可用</th><th class="num">安全库存</th><th>操作</th></tr></thead>
        <tbody>${list.map(r => `<tr>
          <td>${esc(r.sku_code)}</td><td>${esc(r.sku_name)}</td><td>${esc(r.zone_code)}</td>
          <td>${esc(r.location_code)}</td><td>${esc(r.batch_no)}</td>
          <td class="num">${num(r.qty)}</td><td class="num">${num(r.available_qty)}</td>
          <td class="num">${num(r.safety_stock)}</td>
          <td><button class="btn sm" data-move="${r.id}">移位</button>
              <button class="btn sm" data-adjust="${r.id}">调整</button></td></tr>`).join('')}</tbody>
      </table>
    </div>`;
  document.getElementById('stSearch').onclick = () => renderStockList(
    document.getElementById('stKw').value.trim(), document.getElementById('stBelow').checked);
  document.getElementById('stBelow').onchange = () => renderStockList(
    document.getElementById('stKw').value.trim(), document.getElementById('stBelow').checked);

  box.querySelectorAll('[data-move]').forEach(b => {
    b.onclick = async () => {
      const row = list.find(r => String(r.id) === b.dataset.move);
      const locs = await api('/locations');
      modal({
        title: '库内移位 · ' + esc(row.sku_name),
        body: `<div class="form-row"><div class="item"><label>源库位</label>
            <input class="field" value="${esc(row.location_code)} 批次 ${esc(row.batch_no)} 数量 ${num(row.qty)}" disabled></div></div>
          <div class="form-row">
            <div class="item"><label>目标库位</label><select class="field" id="m_loc">
              ${locs.map(l => `<option value="${l.id}">${esc(l.code)}（已用 ${num(l.used_qty)}/${num(l.capacity)}）</option>`).join('')}
            </select></div>
            <div class="item"><label>移位数量</label><input class="field" id="m_qty" type="number" value="${num(row.qty)}"></div>
          </div>`,
        footer: `<button class="btn" data-close2>取消</button><button class="btn primary" id="m_save">确认移位</button>`
      });
      document.querySelector('[data-close2]').onclick = closeModal;
      document.getElementById('m_save').onclick = async () => {
        try {
          await api('/stocks/move', {
            method: 'POST',
            body: {
              requestId: requestId(), stockId: row.id,
              toLocationId: Number(document.getElementById('m_loc').value),
              qty: Number(document.getElementById('m_qty').value)
            }
          });
          closeModal(); toast('移位完成，已写入 MOVE 流水', 'ok'); renderStockList();
        } catch (e) { fail(e); }
      };
    };
  });
  box.querySelectorAll('[data-adjust]').forEach(b => {
    b.onclick = () => {
      const row = list.find(r => String(r.id) === b.dataset.adjust);
      modal({
        title: '库存调整 · ' + esc(row.sku_name),
        body: `<div class="form-row"><div class="item"><label>当前账面数量</label>
            <input class="field" value="${num(row.qty)}" disabled></div>
          <div class="item"><label>调整后数量</label><input class="field" id="a_qty" type="number" value="${num(row.qty)}"></div></div>
          <div class="form-row"><div class="item"><label>调整原因</label>
            <input class="field" id="a_reason" placeholder="如 破损报废 / 账实差异"></div></div>`,
        footer: `<button class="btn" data-close2>取消</button><button class="btn primary" id="a_save">确认调整</button>`
      });
      document.querySelector('[data-close2]').onclick = closeModal;
      document.getElementById('a_save').onclick = async () => {
        try {
          await api('/stocks/adjust', {
            method: 'POST',
            body: {
              requestId: requestId(), stockId: row.id,
              newQty: Number(document.getElementById('a_qty').value),
              reason: document.getElementById('a_reason').value.trim()
            }
          });
          closeModal(); toast('库存调整完成，已写入 ADJUST 流水', 'ok'); renderStockList();
        } catch (e) { fail(e); }
      };
    };
  });
}

async function renderTxn(type = '') {
  const list = await api('/stock-transactions?limit=100' + (type ? '&type=' + type : ''));
  const box = document.getElementById('stockBody');
  box.innerHTML = `<div class="card">
      <h3>库存事务流水 <span class="tip">最近 ${list.length} 条</span></h3>
      <div class="toolbar">
        <select class="field" id="txnType">
          <option value="">全部类型</option>
          ${['INBOUND', 'OUTBOUND', 'MOVE', 'ADJUST'].map(t =>
    `<option value="${t}" ${type === t ? 'selected' : ''}>${TXN_TEXT[t]}</option>`).join('')}
        </select>
      </div>
      <table class="grid">
        <thead><tr><th>事务号</th><th>类型</th><th>商品</th><th>库位</th><th>批次</th>
          <th class="num">变动</th><th class="num">变动前</th><th class="num">变动后</th>
          <th>来源单据</th><th>操作人</th><th>时间</th></tr></thead>
        <tbody>${list.map(t => `<tr>
          <td>${esc(t.txn_no)}</td><td>${TXN_TEXT[t.txn_type] || t.txn_type}</td>
          <td>${esc(t.sku_code)} ${esc(t.sku_name)}</td><td>${esc(t.location_code)}</td>
          <td>${esc(t.batch_no)}</td>
          <td class="num" style="color:${num(t.change_qty) < 0 ? '#b91c1c' : '#15803d'}">${num(t.change_qty) > 0 ? '+' : ''}${num(t.change_qty)}</td>
          <td class="num">${num(t.before_qty)}</td><td class="num">${num(t.after_qty)}</td>
          <td>${esc(t.biz_order_no || '—')}</td><td>${esc(t.operator)}</td><td>${esc(t.created_at)}</td></tr>`).join('')}</tbody>
      </table>
    </div>`;
  document.getElementById('txnType').onchange = e => renderTxn(e.target.value);
}

async function renderStocktake() {
  const [list, tree] = await Promise.all([api('/stocktakes'), api('/warehouses')]);
  const zones = tree[0].zones;
  const box = document.getElementById('stockBody');
  box.innerHTML = `<div class="card">
      <h3>盘点单 <span class="tip">共 ${list.length} 张</span></h3>
      <div class="toolbar">
        <select class="field" id="tk_zone">
          <option value="">全仓盘点</option>
          ${zones.map(z => `<option value="${z.id}">${esc(z.code)} ${esc(z.name)}</option>`).join('')}
        </select>
        <button class="btn primary" id="tk_create">＋ 创建盘点单</button>
      </div>
      <table class="grid">
        <thead><tr><th>盘点单号</th><th>盘点范围</th><th>状态</th><th class="num">明细条数</th>
          <th class="num">差异条数</th><th>制单人</th><th>创建时间</th><th>操作</th></tr></thead>
        <tbody>${list.map(s => `<tr>
          <td>${esc(s.stocktake_no)}</td><td>${esc(s.zone_name || '全仓')}</td><td>${badge(s.status)}</td>
          <td class="num">${num(s.item_count)}</td><td class="num">${num(s.diff_count)}</td>
          <td>${esc(s.creator)}</td><td>${esc(s.created_at)}</td>
          <td><button class="btn sm" data-take="${s.id}">查看处理</button></td></tr>`).join('')}</tbody>
      </table>
    </div>`;
  document.getElementById('tk_create').onclick = async () => {
    try {
      const zoneId = document.getElementById('tk_zone').value;
      const r = await api('/stocktakes', {
        method: 'POST', body: zoneId ? { zoneId: Number(zoneId) } : {}
      });
      toast(`盘点单 ${r.stocktakeNo} 已创建，共 ${r.itemCount} 条明细`, 'ok');
      renderStocktake();
    } catch (e) { fail(e); }
  };
  box.querySelectorAll('[data-take]').forEach(b => {
    b.onclick = () => stocktakeDetail(b.dataset.take);
  });
}

async function stocktakeDetail(id) {
  const o = await api('/stocktakes/' + id);
  const editable = ['OPEN', 'COUNTING'].includes(o.status);
  modal({
    title: '盘点单 ' + esc(o.stocktake_no),
    wide: true,
    body: `<div class="detail-grid">
        <div><div class="k">状态</div>${badge(o.status)}</div>
        <div><div class="k">盘点范围</div>${esc(o.zone_name || '全仓')}</div>
        <div><div class="k">制单人</div>${esc(o.creator)}</div>
        <div><div class="k">差异条数</div>${num(o.diff_count)}</div>
      </div>
      <table class="grid">
        <thead><tr><th>商品</th><th>库位</th><th>批次</th><th class="num">账面数量</th>
          <th>实盘数量</th><th class="num">差异</th><th>差异原因</th></tr></thead>
        <tbody>${o.items.map(i => `<tr>
          <td>${esc(i.sku_code)} ${esc(i.sku_name)}</td><td>${esc(i.location_code)}</td>
          <td>${esc(i.batch_no)}</td><td class="num">${num(i.book_qty)}</td>
          <td>${editable
      ? `<input class="field" data-actual="${i.id}" type="number" value="${i.actual_qty === null ? '' : num(i.actual_qty)}" style="width:86px">`
      : num(i.actual_qty)}</td>
          <td class="num" style="color:${num(i.diff_qty) === 0 ? '#374151' : '#b45309'}">${num(i.diff_qty) > 0 ? '+' : ''}${num(i.diff_qty)}</td>
          <td>${editable ? `<input class="field" data-reason="${i.id}" value="${esc(i.reason || '')}" placeholder="选填" style="width:120px">` : esc(i.reason || '—')}</td>
        </tr>`).join('')}</tbody>
      </table>`,
    footer: `${editable ? '<button class="btn" id="tk_save">保存实盘数量</button>' : ''}
      ${o.status === 'COUNTING' ? '<button class="btn primary" id="tk_confirm">差异确认并调整库存</button>' : ''}
      <button class="btn" data-close2>关闭</button>`
  });
  document.querySelector('[data-close2]').onclick = closeModal;
  const saveBtn = document.getElementById('tk_save');
  if (saveBtn) saveBtn.onclick = async () => {
    const items = [...document.querySelectorAll('[data-actual]')]
      .filter(inp => inp.value !== '')
      .map(inp => ({
        itemId: Number(inp.dataset.actual),
        actualQty: Number(inp.value),
        reason: (document.querySelector(`[data-reason="${inp.dataset.actual}"]`) || {}).value || ''
      }));
    if (!items.length) return toast('请至少录入一条实盘数量', 'err');
    try {
      const r = await api(`/stocktakes/${id}/records`, { method: 'POST', body: { items } });
      toast(`已保存，差异 ${r.diffCount} 条`, 'ok');
      stocktakeDetail(id);
      renderStocktake();
    } catch (e) { fail(e); }
  };
  const confirmBtn = document.getElementById('tk_confirm');
  if (confirmBtn) confirmBtn.onclick = async () => {
    try {
      const r = await api(`/stocktakes/${id}/confirm`, {
        method: 'POST', body: { requestId: requestId() }
      });
      toast(`盘点确认完成，调整 ${r.adjustedLines.length} 条库存`, 'ok');
      stocktakeDetail(id);
      renderStocktake();
    } catch (e) { fail(e); }
  };
}

/* ---------------- 作业任务 ---------------- */
let taskFilter = '';
async function pageTask() {
  const list = await api('/tasks' + (taskFilter ? '?status=' + taskFilter : ''));
  content.innerHTML = `<div class="card">
      <h3>作业任务池 <span class="tip">共 ${list.length} 条</span></h3>
      <div class="toolbar">
        <select class="field" id="taskFilter">
          <option value="">全部状态</option>
          ${['PENDING', 'ASSIGNED', 'DONE', 'CANCELLED'].map(s =>
    `<option value="${s}" ${taskFilter === s ? 'selected' : ''}>${STATUS[s][0]}</option>`).join('')}
        </select>
      </div>
      <table class="grid">
        <thead><tr><th>任务号</th><th>类型</th><th>来源单据</th><th>商品</th><th>批次</th>
          <th>源库位</th><th>目标库位</th><th class="num">数量</th><th>状态</th><th>执行人</th><th>操作</th></tr></thead>
        <tbody>${list.map(t => `<tr>
          <td>${esc(t.task_no)}</td><td>${TYPE_TEXT[t.task_type] || t.task_type}</td>
          <td>${esc(t.source_order_no || '—')}</td><td>${esc(t.sku_code)} ${esc(t.sku_name)}</td>
          <td>${esc(t.batch_no || '—')}</td><td>${esc(t.from_location_code || '—')}</td>
          <td>${esc(t.to_location_code || '—')}</td><td class="num">${num(t.qty)}</td>
          <td>${badge(t.status)}</td><td>${esc(t.assignee || '—')}</td>
          <td>${t.status === 'PENDING' ? `<button class="btn sm" data-assign="${t.id}">派工</button>` : ''}
              ${t.task_type === 'PICK' && t.status !== 'DONE' && t.status !== 'CANCELLED'
      ? `<button class="btn sm primary" data-pick="${t.id}">拣货确认</button>` : ''}</td></tr>`).join('')}</tbody>
      </table>
    </div>`;
  document.getElementById('taskFilter').onchange = e => { taskFilter = e.target.value; pageTask(); };
  content.querySelectorAll('[data-assign]').forEach(b => {
    b.onclick = async () => {
      try {
        await api(`/tasks/${b.dataset.assign}/assign`, { method: 'POST', body: { assignee: USER.username } });
        toast('派工完成', 'ok'); pageTask();
      } catch (e) { fail(e); }
    };
  });
  content.querySelectorAll('[data-pick]').forEach(b => {
    b.onclick = async () => {
      try {
        const r = await api(`/tasks/${b.dataset.pick}/pick-confirm`, {
          method: 'POST', body: { requestId: requestId() }
        });
        toast(`拣货确认成功，扣减库存 ${r.qty} 件`, 'ok');
        pageTask();
      } catch (e) { fail(e); }
    };
  });
}

/* ---------------- 报表中心 ---------------- */
let reportTab = 'io';
async function pageReport() {
  content.innerHTML = `<div class="tabs">
      <button data-tab="io" class="${reportTab === 'io' ? 'active' : ''}">收发存汇总</button>
      <button data-tab="turn" class="${reportTab === 'turn' ? 'active' : ''}">周转与呆滞</button>
    </div><div id="reportBody"></div>`;
  content.querySelectorAll('.tabs button').forEach(b => {
    b.onclick = () => { reportTab = b.dataset.tab; pageReport(); };
  });
  if (reportTab === 'io') await renderIo(); else await renderTurnover();
}

async function renderIo(start = '', end = '') {
  const d = await api(`/reports/io-summary?start=${start}&end=${end}`);
  const box = document.getElementById('reportBody');
  box.innerHTML = `<div class="card">
      <h3>收发存汇总表 <span class="tip">${d.start} 至 ${d.end}　期初 + 入库 − 出库 ± 调整 = 期末</span></h3>
      <div class="toolbar">
        <input class="field" type="date" id="r_start" value="${d.start}">
        <span class="hint">至</span>
        <input class="field" type="date" id="r_end" value="${d.end}">
        <button class="btn" id="r_query">查询</button>
        <div class="grow"></div>
        <button class="btn" id="r_export">导出 CSV</button>
      </div>
      <table class="grid">
        <thead><tr><th>商品编码</th><th>商品名称</th><th>单位</th><th class="num">期初</th>
          <th class="num">入库</th><th class="num">出库</th><th class="num">调整</th><th class="num">期末</th></tr></thead>
        <tbody>${d.rows.map(r => `<tr>
          <td>${esc(r.sku_code)}</td><td>${esc(r.sku_name)}</td><td>${esc(r.unit)}</td>
          <td class="num">${num(r.opening)}</td><td class="num">${num(r.in_qty)}</td>
          <td class="num">${num(r.out_qty)}</td>
          <td class="num">${num(r.adjust_qty) > 0 ? '+' : ''}${num(r.adjust_qty)}</td>
          <td class="num"><b>${num(r.closing)}</b></td></tr>`).join('')}</tbody>
        <tfoot><tr><td colspan="3">合计</td>
          <td class="num">${num(d.total.opening)}</td><td class="num">${num(d.total.inQty)}</td>
          <td class="num">${num(d.total.outQty)}</td><td class="num">${num(d.total.adjustQty)}</td>
          <td class="num">${num(d.total.closing)}</td></tr></tfoot>
      </table>
    </div>`;
  document.getElementById('r_query').onclick = () => renderIo(
    document.getElementById('r_start').value, document.getElementById('r_end').value);
  document.getElementById('r_export').onclick = () => {
    const head = ['商品编码', '商品名称', '单位', '期初', '入库', '出库', '调整', '期末'];
    const lines = [head.join(',')].concat(d.rows.map(r =>
      [r.sku_code, r.sku_name, r.unit, num(r.opening), num(r.in_qty), num(r.out_qty), num(r.adjust_qty), num(r.closing)].join(',')));
    const blob = new Blob(['\ufeff' + lines.join('\n')], { type: 'text/csv;charset=utf-8' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `收发存汇总_${d.start}_${d.end}.csv`;
    a.click();
    toast('报表已导出', 'ok');
  };
}

async function renderTurnover() {
  const list = await api('/reports/turnover?days=30');
  const box = document.getElementById('reportBody');
  box.innerHTML = `<div class="card">
      <h3>库存周转与呆滞分析 <span class="tip">统计区间：近 30 天出库量；可支撑天数 = 当前库存 ÷ 日均出库</span></h3>
      <table class="grid">
        <thead><tr><th>商品编码</th><th>商品名称</th><th class="num">当前库存</th>
          <th class="num">近 30 天出库</th><th class="num">可支撑天数</th><th>周转评价</th></tr></thead>
        <tbody>${list.map(r => {
    const days = num(r.cover_days);
    const tag = num(r.out_qty) === 0 ? '<span class="badge gray">呆滞（30 天无出库）</span>'
      : days > 60 ? '<span class="badge orange">周转偏慢</span>' : '<span class="badge green">周转正常</span>';
    return `<tr><td>${esc(r.sku_code)}</td><td>${esc(r.sku_name)}</td>
          <td class="num">${num(r.stock_qty)}</td><td class="num">${num(r.out_qty)}</td>
          <td class="num">${days >= 9999 ? '—' : days}</td><td>${tag}</td></tr>`;
  }).join('')}</tbody>
      </table>
    </div>`;
}

/* ---------------- 系统管理 ---------------- */
let adminTab = 'user';
async function pageAdmin() {
  content.innerHTML = `<div class="tabs">
      <button data-tab="user" class="${adminTab === 'user' ? 'active' : ''}">用户与角色</button>
      <button data-tab="log" class="${adminTab === 'log' ? 'active' : ''}">操作日志</button>
    </div><div id="adminBody"></div>`;
  content.querySelectorAll('.tabs button').forEach(b => {
    b.onclick = () => { adminTab = b.dataset.tab; pageAdmin(); };
  });
  if (adminTab === 'user') await renderUsers(); else await renderLogs();
}

async function renderUsers() {
  const [users, roles] = await Promise.all([api('/users'), api('/roles')]);
  const box = document.getElementById('adminBody');
  box.innerHTML = `<div class="card">
      <h3>用户与角色 <span class="tip">共 ${users.length} 个账号</span></h3>
      <div class="toolbar"><div class="grow"></div>
        <button class="btn primary" id="u_add">＋ 新增用户</button></div>
      <table class="grid">
        <thead><tr><th>账号</th><th>姓名</th><th>角色</th><th>状态</th><th>创建时间</th><th>操作</th></tr></thead>
        <tbody>${users.map(u => `<tr>
          <td>${esc(u.username)}</td><td>${esc(u.real_name)}</td>
          <td>${esc(u.role_names || '—')}</td>
          <td>${num(u.status) === 1 ? '<span class="badge green">启用</span>' : '<span class="badge gray">停用</span>'}</td>
          <td>${esc(u.created_at)}</td>
          <td><button class="btn sm" data-toggle="${u.id}" data-status="${num(u.status) === 1 ? 0 : 1}">
            ${num(u.status) === 1 ? '停用' : '启用'}</button></td></tr>`).join('')}</tbody>
      </table>
      <div class="hint">角色说明：${roles.map(r => `${esc(r.role_name)}（${esc(r.role_code)}）`).join('　')}</div>
    </div>`;
  box.querySelectorAll('[data-toggle]').forEach(b => {
    b.onclick = async () => {
      try {
        await api(`/users/${b.dataset.toggle}/status`, {
          method: 'POST', body: { status: Number(b.dataset.status) }
        });
        toast('账号状态已更新', 'ok'); renderUsers();
      } catch (e) { fail(e); }
    };
  });
  document.getElementById('u_add').onclick = () => {
    modal({
      title: '新增用户',
      body: `<div class="form-row">
          <div class="item"><label>登录账号</label><input class="field" id="u_name"></div>
          <div class="item"><label>姓名</label><input class="field" id="u_real"></div>
        </div>
        <div class="form-row">
          <div class="item"><label>初始密码</label><input class="field" id="u_pwd" type="password" value="123456"></div>
          <div class="item"><label>角色</label><select class="field" id="u_role">
            ${roles.map(r => `<option value="${r.id}">${esc(r.role_name)}</option>`).join('')}
          </select></div>
        </div>`,
      footer: `<button class="btn" data-close2>取消</button><button class="btn primary" id="u_save">保存</button>`
    });
    document.querySelector('[data-close2]').onclick = closeModal;
    document.getElementById('u_save').onclick = async () => {
      try {
        await api('/users', {
          method: 'POST',
          body: {
            username: document.getElementById('u_name').value.trim(),
            realName: document.getElementById('u_real').value.trim(),
            password: document.getElementById('u_pwd').value,
            roleIds: [Number(document.getElementById('u_role').value)]
          }
        });
        closeModal(); toast('用户已创建', 'ok'); renderUsers();
      } catch (e) { fail(e); }
    };
  };
}

async function renderLogs() {
  const logs = await api('/logs?limit=60');
  const box = document.getElementById('adminBody');
  box.innerHTML = `<div class="card">
      <h3>操作日志 <span class="tip">最近 ${logs.length} 条</span></h3>
      <table class="grid">
        <thead><tr><th>时间</th><th>操作人</th><th>动作</th><th>对象</th><th>详情</th><th>IP</th></tr></thead>
        <tbody>${logs.map(l => `<tr>
          <td>${esc(l.created_at)}</td><td>${esc(l.username)}</td><td>${esc(l.action)}</td>
          <td>${esc(l.target || '—')}</td><td>${esc(l.detail || '—')}</td><td>${esc(l.ip)}</td></tr>`).join('')}</tbody>
      </table>
    </div>`;
}

/* ---------------- 启动 ---------------- */
buildMenu();
navigate((USER.menus && USER.menus[0]) || 'dashboard');
