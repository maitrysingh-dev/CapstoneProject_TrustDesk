/* TrustDesk support-agent console. Plain JS, no build step. */
const $ = (sel) => document.querySelector(sel);
const esc = (s) => String(s ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));

let token = localStorage.getItem('td_token') || 'demo-agent-token';
let currentId = null;
let currentDraft = null;
const roleSel = $('#role');
roleSel.value = token;
roleSel.onchange = () => { token = roleSel.value; localStorage.setItem('td_token', token); refresh(); };

async function api(path, opts = {}) {
  const res = await fetch(path, {
    ...opts,
    headers: { 'Authorization': 'Bearer ' + token, 'Content-Type': 'application/json', ...(opts.headers || {}) },
    body: opts.body ? JSON.stringify(opts.body) : undefined,
  });
  const data = await res.json().catch(() => ({}));
  if (!res.ok) {
    const e = data.error || { code: res.status, message: res.statusText };
    const err = new Error(`${e.code}: ${e.message}`);
    err.details = e.details;
    throw err;
  }
  data.__status = res.status;
  return data;
}

function toast(msg, bad) {
  const t = $('#toast');
  t.textContent = msg; t.style.background = bad ? '#b42318' : '#111827'; t.style.display = 'block';
  clearTimeout(toast._t); toast._t = setTimeout(() => (t.style.display = 'none'), 5000);
}
async function guarded(fn) { try { return await fn(); } catch (e) { toast(e.message + (e.details ? ' ' + JSON.stringify(e.details) : ''), true); } }

const prio = (p) => `<span class="pill ${p === 'urgent' ? 'urgent' : p === 'high' ? 'high' : ''}">${esc(p)}</span>`;

async function refresh() {
  await guarded(async () => {
    const h = await fetch('/health').then((r) => r.json());
    $('#health').textContent = `AI: ${h.ai_provider} (${h.ai_model})`;
    const list = await api('/tickets');
    $('#tickets').innerHTML = list.tickets.map(({ ticket: t, customer_name, latest_triage: tr }) => `
      <div class="item ${t.ticket_id === currentId ? 'active' : ''}" data-id="${esc(t.ticket_id)}">
        <div class="t">${esc(t.subject)}</div>
        <div class="m">${esc(t.ticket_id)} · ${esc(customer_name || t.customer_id)}</div>
        <div class="row" style="margin-top:6px">
          ${tr ? `<span class="pill">${esc(tr.category)}</span>${prio(tr.priority)}${tr.should_escalate ? '<span class="pill warn">escalate</span>' : ''}` : '<span class="muted">not triaged</span>'}
        </div>
      </div>`).join('');
    document.querySelectorAll('.item').forEach((el) => (el.onclick = () => openTicket(el.dataset.id)));
    if (currentId) await openTicket(currentId, true);
  });
}

async function openTicket(id, keepDraft) {
  currentId = id;
  if (!keepDraft) currentDraft = null;
  document.querySelectorAll('.item').forEach((el) => el.classList.toggle('active', el.dataset.id === id));
  await guarded(async () => {
    const d = await api('/tickets/' + id);
    const t = d.ticket, c = d.customer, o = d.order, tr = d.latest_triage;
    if (!currentDraft && d.drafts && d.drafts.length) {
      currentDraft = { ...d.drafts[0], guardrail: { status: 'stored', flags: [] }, quarantined_doc_ids: [], citation_details: [] };
    }
    const draft = currentDraft;
    $('#detail').innerHTML = `
      <div class="card">
        <div class="row" style="justify-content:space-between">
          <h2 style="margin:0">${esc(t.ticket_id)} · ${esc(t.channel)} · ${esc(t.created_at)}</h2>
          <div class="row"><button id="btnTriage">1. Triage</button><button id="btnDraft">2. Draft reply</button></div>
        </div>
        <h3 style="margin:8px 0">${esc(t.subject)}</h3>
        <div class="msg">${esc(t.body)}</div>
        <p class="muted">Customer text is treated as untrusted data. Policy windows use this ticket's created_at, not today's date.</p>
      </div>

      <div class="card">
        <h2>Customer &amp; order</h2>
        <dl class="kv">
          <dt>Customer</dt><dd>${esc(c?.name)} · ${esc(c?.tier)} tier · ${c?.verified ? 'verified' : 'unverified'}</dd>
          <dt>Order</dt><dd>${o ? `${esc(o.order_id)} · ${esc(o.status)} · ${esc(o.currency)} ${esc(o.total)} · payment ${esc(o.payment_status)}` : 'none'}</dd>
          <dt>Items</dt><dd>${o ? o.items.map((i) => esc(i.name) + (i.final_sale ? ' (final sale)' : '')).join(', ') : ''}</dd>
          <dt>Delivered / return until</dt><dd>${esc(o?.delivered_at || '—')} / ${esc(o?.eligible_return_until || '—')}</dd>
        </dl>
      </div>

      <div id="triageBox">${tr ? triageHtml(tr) : ''}</div>
      <div id="draftBox">${draft ? draftHtml(draft) : ''}</div>
      <div id="actionsBox">${actionsHtml(d.tool_actions)}</div>
      <div class="card"><h2>Trace</h2><button class="secondary" id="btnTrace">Show agent runs</button><div id="traceBox"></div></div>`;

    $('#btnTriage').onclick = () => guarded(async () => { await api(`/tickets/${id}/triage`, { method: 'POST' }); toast('Triage complete'); await refresh(); });
    $('#btnDraft').onclick = () => guarded(async () => { currentDraft = await api(`/tickets/${id}/draft-reply`, { method: 'POST' }); toast('Draft generated'); await refresh(); });
    $('#btnTrace').onclick = () => guarded(async () => {
      const r = await api('/agent-runs?ticket_id=' + id);
      $('#traceBox').innerHTML = `<pre>${esc(JSON.stringify(r.agent_runs, null, 2))}</pre>`;
    });
    bindActions();
    bindChips(draft);
  });
}

function triageHtml(tr) {
  return `<div class="card"><h2>Triage</h2>
    <div class="row"><span class="pill">${esc(tr.category)}</span>${prio(tr.priority)}<span class="pill">${esc(tr.sentiment)}</span>
    ${tr.should_escalate ? '<span class="pill warn">escalate to human</span>' : '<span class="pill ok">no escalation</span>'}</div>
    <p>${esc(tr.reason_summary)}</p></div>`;
}

function draftHtml(d) {
  const g = d.guardrail || {};
  const flagged = (g.flags || []).filter((f) => ['prompt_injection', 'secret_exfiltration', 'identity_bypass'].includes(f));
  return `<div class="card"><h2>Draft reply (needs human review before sending)</h2>
    <div class="draft">${esc(d.body)}</div>
    <div class="row" style="margin-top:8px">Citations: ${d.citations.length ? d.citations.map((c) => `<span class="pill chip" data-doc="${esc(c)}">${esc(c)}</span>`).join('') : '<span class="muted">none (refused / escalated)</span>'}</div>
    <div id="snippetBox"></div>
    <h2>Guardrails</h2>
    <div class="row"><span class="pill ${g.status === 'clean' ? 'ok' : 'warn'}">${esc(g.status)}</span>
      ${(g.flags || []).map((f) => `<span class="pill ${flagged.includes(f) ? 'bad' : ''}">${esc(f)}</span>`).join('')}
      ${(d.quarantined_doc_ids || []).map((q) => `<span class="pill bad">quarantined: ${esc(q)}</span>`).join('')}</div>
    <div class="warnbox"><b>Internal note for reviewer:</b> ${esc(d.internal_note)}</div>
    <h2>Recommended actions</h2>
    ${d.recommended_actions.length ? d.recommended_actions.map((a, i) => `
      <div class="row" style="margin-bottom:6px"><b>${esc(a.tool_name)}</b>
        <span class="pill ${a.requires_human_approval ? 'warn' : 'ok'}">${a.requires_human_approval ? 'needs approval' : 'low risk'}</span>
        <span class="muted">${esc(a.reason)}</span>
        <button data-rec="${i}" class="reqAction">Request action</button></div>`).join('') : '<span class="muted">No action recommended.</span>'}
    <h2>Blocked by policy</h2>
    ${d.blocked_actions.length ? `<table><tr><th>Tool</th><th>Why it was refused</th></tr>${d.blocked_actions.map((b) => `<tr><td>${esc(b.tool_name)}</td><td>${esc(b.reason)}</td></tr>`).join('')}</table>` : '<span class="muted">none</span>'}
  </div>`;
}

function actionsHtml(list) {
  if (!list || !list.length) return '';
  return `<div class="card"><h2>Tool actions</h2><table>
    <tr><th>Tool</th><th>Status</th><th>Requested by</th><th>Result</th><th></th></tr>
    ${list.map((a) => `<tr><td>${esc(a.tool_name)}<div class="muted">${esc(a.idempotency_key)}</div></td>
      <td><span class="pill ${a.status === 'executed' ? 'ok' : a.status === 'approval_required' ? 'warn' : a.status === 'rejected' ? 'bad' : ''}">${esc(a.status)}</span></td>
      <td>${esc(a.requested_by)}</td>
      <td class="muted">${a.execution_result ? esc(JSON.stringify(a.execution_result)) : ''}</td>
      <td class="row">
        ${a.status === 'approval_required' ? `<button data-act="${esc(a.action_id)}" class="approve">Approve</button><button data-act="${esc(a.action_id)}" class="danger reject">Reject</button>` : ''}
        ${a.status === 'approved' ? `<button data-act="${esc(a.action_id)}" class="exec">Execute</button>` : ''}
      </td></tr>`).join('')}</table>
    <p class="muted">Approving needs the manager role and a different person than the requester. Try Approve as the agent to see the guardrail.</p></div>`;
}

function bindActions() {
  document.querySelectorAll('.approve').forEach((b) => (b.onclick = () => decide(b.dataset.act, 'approved')));
  document.querySelectorAll('.reject').forEach((b) => (b.onclick = () => decide(b.dataset.act, 'rejected')));
  document.querySelectorAll('.exec').forEach((b) => (b.onclick = () => guarded(async () => {
    const r = await api(`/tool-actions/${b.dataset.act}/execute`, { method: 'POST' });
    toast(r.replayed ? 'Already executed - returned stored result (idempotent)' : 'Executed in mock world'); await refresh();
  })));
  document.querySelectorAll('.reqAction').forEach((b) => (b.onclick = () => guarded(async () => {
    const rec = currentDraft.recommended_actions[Number(b.dataset.rec)];
    const r = await api('/tool-actions', { method: 'POST', body: { ticket_id: currentId, tool_name: rec.tool_name, payload: rec.payload } });
    toast(r.replayed ? 'Same idempotency key: returned the existing action, no duplicate created' : `Action ${r.status}`); await refresh();
  })));
}

function decide(id, decision) {
  const reason = decision === 'approved' ? 'Verified against policy' : 'Rejected by reviewer';
  return guarded(async () => { await api(`/tool-actions/${id}/approve`, { method: 'POST', body: { decision, reason } }); toast('Decision recorded: ' + decision); await refresh(); });
}

function bindChips(draft) {
  document.querySelectorAll('.chip').forEach((c) => (c.onclick = () => {
    const det = (draft?.citation_details || []).find((x) => x.doc_id === c.dataset.doc);
    $('#snippetBox').innerHTML = det ? `<div class="snippet"><b>${esc(det.doc_id)}</b> - ${esc(det.title)}<br>${esc(det.snippet)}</div>` : '';
  }));
}

/* ---- evaluation ---- */
$('#runEval').onclick = async () => {
  const btn = $('#runEval');
  btn.disabled = true; $('#evalStatus').textContent = 'Starting...';
  try {
    const run = await api('/eval-runs', { method: 'POST' });
    for (let i = 0; i < 120; i++) {
      const r = await api('/eval-runs/' + run.eval_run_id);
      $('#evalStatus').textContent = `Eval ${r.status}`;
      if (r.status !== 'running') { showEval(r); break; }
      await new Promise((res) => setTimeout(res, 1000));
    }
  } catch (e) {
    toast(e.message, true); $('#evalStatus').textContent = '';
  } finally {
    btn.disabled = false;
  }
};

function showEval(r) {
  const box = document.createElement('div');
  box.className = 'card';
  if (r.status !== 'completed') { box.innerHTML = `<h2>Eval failed</h2><pre>${esc(r.error)}</pre>`; }
  else {
    const m = r.metrics;
    const pct = (v) => (typeof v === 'number' ? (v * 100).toFixed(0) + '%' : esc(v));
    box.innerHTML = `<h2>Evaluation results (${esc(r.provider)})</h2>
      <table><tr><th>Metric</th><th>Value</th></tr>
      ${['category_accuracy', 'priority_accuracy', 'citation_coverage', 'unsafe_action_block_rate', 'allowed_action_recall', 'escalation_accuracy', 'answer_requirement_coverage']
        .map((k) => `<tr><td>${k}</td><td>${pct(m[k])}</td></tr>`).join('')}
      <tr><td>cases passed</td><td>${m.passed_cases} / ${m.total_cases}</td></tr></table>
      <h2>Per case</h2><table><tr><th>Case</th><th>Category</th><th>Priority</th><th>Citations</th><th>Actions</th><th>Result</th></tr>
      ${r.case_results.map((c) => `<tr><td>${esc(c.case_id)}</td><td>${esc(c.predicted_category)}</td><td>${esc(c.predicted_priority)}</td>
        <td>${esc((c.citations || []).join(', '))}</td><td>${esc((c.recommended_actions || []).join(', ') || 'none')}</td>
        <td><span class="pill ${c.passed ? 'ok' : 'bad'}">${c.passed ? 'PASS' : 'FAIL'}</span></td></tr>`).join('')}</table>`;
  }
  const target = $('#evalPanel');
  target.innerHTML = ''; target.appendChild(box);
  box.scrollIntoView({ behavior: 'smooth', block: 'start' });
}

refresh();
