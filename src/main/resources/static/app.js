(function () {
    "use strict";

    const AUTH_KEY = "jiaoyi.basic";
    const $ = (selector) => document.querySelector(selector);

    const STATUS_LABELS = {
        DRAFT: "草稿",
        PUBLISHED: "投标中",
        OPENED: "已开标",
        EVALUATED: "已评审",
        PUBLICITY: "候选人公示",
        AWARDED: "已定标",
        ARCHIVED: "已归档",
        FAILED: "流标"
    };
    const ROLE_LABELS = { PURCHASER: "采购人", SUPPLIER: "供应商", SUPERVISOR: "监管" };
    const BID_STATUS_LABELS = {
        PENDING: "待提交", SEALED: "已密封", WITHDRAWN: "已撤回",
        OPENED: "已开标", VALID: "有效投标", INVALID: "无效投标"
    };
    const ACTION_LABELS = {
        PROJECT_CREATED: "创建项目草稿",
        DRAFT_UPDATED: "修改项目草稿",
        LOT_PUBLISHED: "发布标段 · 条款冻结",
        BID_SEALED: "提交密封投标",
        BID_WITHDRAWN: "撤回投标",
        LOT_OPENED: "到达截止时间 · 开标完成",
        BID_OPENED: "开启密封投标信封",
        LOT_EVALUATED: "自动评审完成",
        LOT_FAILED: "自动评审 · 流标",
        CANDIDATE_PUBLICITY_STARTED: "开始中标候选人公示",
        LOT_AWARDED: "公示期满 · 定标",
        LOT_ARCHIVED: "归档并生成快照"
    };
    const FLOW = [
        ["PUBLISHED", "发布"], ["OPENED", "开标"], ["EVALUATED", "评审"],
        ["PUBLICITY", "公示"], ["AWARDED", "定标"], ["ARCHIVED", "归档"]
    ];

    const state = {
        me: null,
        lots: [],
        lotId: null,
        detail: null,
        audit: [],
        verify: null,
        auditError: null,
        view: "list",
        refreshing: false,
        submitting: false,
        pendingSubmission: null,
        modalOpen: false,
        lastUpdated: null,
        listRequestSeq: 0,
        detailRequestSeq: 0
    };

    // ------------------------------------------------------------ helpers
    function esc(value) {
        return String(value ?? "").replace(/[&<>"']/g, (ch) => ({
            "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;"
        }[ch]));
    }

    function formatYuan(cents) {
        if (cents === null || cents === undefined) return "—";
        const n = Math.abs(Number(cents));
        const digits = String(n).padStart(3, "0");
        return (Number(cents) < 0 ? "-" : "") + digits.slice(0, -2) + "." + digits.slice(-2);
    }

    function parseYuanToCents(raw) {
        const s = String(raw ?? "").trim().replace(/,/g, "");
        if (!/^\d{1,12}(\.\d{1,2})?$/.test(s)) throw new Error("请输入金额，最多两位小数");
        const [whole, fraction = ""] = s.split(".");
        const cents = Number(whole) * 100 + Number((fraction + "00").slice(0, 2));
        if (!Number.isSafeInteger(cents) || cents <= 0) throw new Error("金额必须大于 0 且不超过可处理范围");
        return cents;
    }

    function formatDateTime(value) {
        if (!value) return "—";
        const d = new Date(value);
        if (Number.isNaN(d.getTime())) return String(value);
        return d.toLocaleString("zh-CN", {
            year: "numeric", month: "2-digit", day: "2-digit",
            hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false
        });
    }

    function toDateTimeLocalValue(value) {
        const d = value instanceof Date ? value : new Date(value);
        const pad = (n) => String(n).padStart(2, "0");
        return `${d.getFullYear()}-${pad(d.getMonth() + 1)}-${pad(d.getDate())}`
            + `T${pad(d.getHours())}:${pad(d.getMinutes())}:${pad(d.getSeconds())}`;
    }

    function localInputToInstant(value) {
        const d = new Date(value);
        if (Number.isNaN(d.getTime())) throw new Error("请选择有效的日期时间");
        return d.toISOString();
    }

    function statusBadge(status) {
        return `<span class="status-badge status-${esc(status.toLowerCase())}">${esc(STATUS_LABELS[status] || status)}</span>`;
    }

    function shortHash(hash) {
        if (!hash) return "—";
        return hash.length > 24 ? `${hash.slice(0, 12)}…${hash.slice(-10)}` : hash;
    }

    function arrayBufferToBase64(buffer) {
        const bytes = new Uint8Array(buffer);
        let binary = "";
        const chunk = 0x8000;
        for (let i = 0; i < bytes.length; i += chunk) {
            binary += String.fromCharCode.apply(null, bytes.subarray(i, i + chunk));
        }
        return btoa(binary);
    }

    function base64ToBytes(value) {
        const binary = atob(value);
        const bytes = new Uint8Array(binary.length);
        for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
        return bytes;
    }

    function toast(message, type) {
        const node = document.createElement("div");
        node.className = `toast ${type || ""}`.trim();
        node.textContent = message;
        $("#toast-root").appendChild(node);
        window.setTimeout(() => {
            node.style.opacity = "0";
            node.style.transform = "translateY(6px)";
            node.style.transition = "all .2s ease";
            window.setTimeout(() => node.remove(), 230);
        }, type === "error" ? 5200 : 3300);
    }

    function setHidden(selector, hidden) {
        $(selector).hidden = hidden;
    }

    function showError(selector, message) {
        const node = $(selector);
        node.textContent = message || "";
        node.hidden = !message;
    }

    // ------------------------------------------------------------ API & auth
    async function api(path, options) {
        const opts = Object.assign({}, options || {});
        const headers = Object.assign({}, opts.headers || {});
        const token = sessionStorage.getItem(AUTH_KEY);
        if (token) headers.Authorization = "Basic " + token;
        let body = opts.body;
        if (body !== undefined && body !== null && typeof body !== "string") {
            body = JSON.stringify(body);
            headers["Content-Type"] = "application/json";
        }
        opts.headers = headers;
        opts.body = body;
        let res;
        try {
            res = await fetch(path, opts);
        } catch (networkError) {
            const error = new Error("网络异常，无法连接服务");
            error.network = true;
            throw error;
        }
        const text = await res.text();
        let data = null;
        if (text) {
            try { data = JSON.parse(text); } catch (ignored) { data = { message: text }; }
        }
        if (!res.ok) {
            const error = new Error((data && data.message) || `请求失败（HTTP ${res.status}）`);
            error.status = res.status;
            error.code = data && data.code;
            throw error;
        }
        return data;
    }

    async function signIn(username, password) {
        let token;
        try {
            token = btoa(username + ":" + password);
        } catch (e) {
            throw new Error("登录账号或密码包含不支持的字符");
        }
        sessionStorage.setItem(AUTH_KEY, token);
        try {
            const me = await api("/api/auth/me");
            state.me = me;
            return me;
        } catch (e) {
            sessionStorage.removeItem(AUTH_KEY);
            state.me = null;
            throw e;
        }
    }

    function clearSession() {
        sessionStorage.removeItem(AUTH_KEY);
        state.me = null;
        state.lots = [];
        state.detail = null;
        state.audit = [];
        state.verify = null;
        state.lotId = null;
        state.view = "list";
        state.pendingSubmission = null;
    }

    function showLogin() {
        setHidden("#app", true);
        setHidden("#login-screen", false);
        setHidden("#login-error", true);
        $("#login-form").reset();
    }

    function showApp() {
        setHidden("#login-screen", true);
        setHidden("#app", false);
        $("#user-name").textContent = state.me.displayName;
        $("#user-name").title = state.me.username;
        $("#user-org").textContent = state.me.orgName;
        $("#user-role").textContent = ROLE_LABELS[state.me.role] || state.me.role;
        $("#new-lot-btn").hidden = state.me.role !== "PURCHASER";
    }

    // ------------------------------------------------------------ list view
    async function loadLots() {
        const seq = ++state.listRequestSeq;
        if (state.view === "list") showError("#list-error", "");
        try {
            const lots = await api("/api/lots");
            // A slow list response must not pull the user out of a detail view opened meanwhile.
            if (seq !== state.listRequestSeq || state.view !== "list") return;
            state.lots = lots;
            renderList();
        } catch (e) {
            if (seq !== state.listRequestSeq || state.view !== "list") return;
            showError("#list-error", e.message);
            if (e.status === 401) forceLogout("登录状态已失效，请重新登录");
        }
    }

    function renderList() {
        setHidden("#detail-view", true);
        setHidden("#list-view", false);
        state.view = "list";
        const container = $("#lots");
        if (!state.lots.length) {
            container.innerHTML = "";
            $("#empty-list").hidden = false;
            $("#empty-list-hint").textContent = state.me.role === "PURCHASER"
                ? "点击右上角“新建采购项目”，保存草稿后发布。"
                : "还没有已发布的采购项目，请稍后再来。";
            return;
        }
        $("#empty-list").hidden = true;
        container.innerHTML = state.lots.map(lotSummaryCard).join("");
    }

    function lotSummaryCard(lot) {
        const resultFact = lot.winningPriceCents !== null && lot.winningPriceCents !== undefined
            ? `<div class="fact"><label>${lot.status === "PUBLICITY" ? "中标候选人报价" : "中标价"}</label><strong class="money">¥ ${formatYuan(lot.winningPriceCents)}</strong></div>`
            : `<div class="fact"><label>评审规则</label><strong class="mono" style="font-size:12px">LOWEST_PRICE_V1</strong></div>`;
        const desc = lot.description ? esc(lot.description) : "未填写项目概况";
        return `
        <article class="lot-card">
            <div class="lot-card-head">
                <div>
                    <span class="lot-no">${esc(lot.projectNo)} · 标段 01</span>
                    <h3 class="lot-name">${esc(lot.name)}</h3>
                </div>
                ${statusBadge(lot.status)}
            </div>
            <p class="lot-desc">${desc}</p>
            <div class="lot-facts">
                <div class="fact"><label>最高限价</label><strong class="money">¥ ${formatYuan(lot.maxPriceCents)}</strong></div>
                <div class="fact"><label>投标截止</label><strong>${formatDateTime(lot.bidDeadline)}</strong></div>
                ${resultFact}
                <div class="fact"><label>采购人</label><strong style="font-size:12px;font-weight:600">${esc(lot.purchaserOrgName)}</strong></div>
            </div>
            <div class="lot-card-foot">
                <span class="lot-owner">${lot.manage ? "你负责的项目" : "标段号 01 · 单标段采购"}</span>
                <button class="btn btn-outline btn-sm" type="button" data-open-lot="${lot.lotId}">
                    ${state.me.role === "SUPPLIER" && lot.status === "PUBLISHED" ? "查看 / 投标 →" : "查看详情 →"}
                </button>
            </div>
        </article>`;
    }

    function showList() {
        state.listRequestSeq++;
        state.detailRequestSeq++;
        state.refreshing = false;
        state.view = "list";
        state.lotId = null;
        state.detail = null;
        state.pendingSubmission = null;
        setHidden("#detail-view", true);
        setHidden("#list-view", false);
        loadLots();
        window.scrollTo({ top: 0, behavior: "smooth" });
    }

    async function openLot(lotId) {
        state.listRequestSeq++;
        state.refreshing = false;
        state.lotId = lotId;
        state.detail = null;
        state.audit = [];
        state.verify = null;
        state.pendingSubmission = null;
        state.view = "detail";
        setHidden("#list-view", true);
        setHidden("#detail-view", false);
        $("#detail-content").innerHTML = '<div class="loading-note">正在加载标段…</div>';
        showError("#detail-error", "");
        await refreshDetail(true);
        window.scrollTo({ top: 0, behavior: "smooth" });
    }

    // ------------------------------------------------------------ detail
    function captureBidDraft() {
        const form = $("#bid-form");
        if (!form) return null;
        return {
            price: $("#bid-price")?.value || "",
            days: $("#bid-days")?.value || "",
            remark: $("#bid-remark")?.value || ""
        };
    }

    function restoreBidDraft(draft) {
        if (!draft) return;
        if ($("#bid-price")) $("#bid-price").value = draft.price;
        if ($("#bid-days")) $("#bid-days").value = draft.days;
        if ($("#bid-remark")) $("#bid-remark").value = draft.remark;
    }

    async function refreshDetail(showLoading) {
        if (!state.lotId) return;
        const reqSeq = ++state.detailRequestSeq;
        state.refreshing = true;
        const lotId = state.lotId;
        const bidDraft = captureBidDraft();
        try {
            if (showLoading && !state.detail) {
                $("#detail-content").innerHTML = '<div class="loading-note">正在加载标段…</div>';
            }
            const detail = await api(`/api/lots/${lotId}`);
            if (reqSeq !== state.detailRequestSeq || state.view !== "detail" || state.lotId !== lotId) return;
            state.detail = detail;
            state.lastUpdated = new Date();
            state.auditError = null;
            await loadAuditForDetail(reqSeq);
            if (reqSeq !== state.detailRequestSeq || state.view !== "detail" || state.lotId !== lotId) return;
            showError("#detail-error", "");
            renderDetail();
            restoreBidDraft(bidDraft);
        } catch (e) {
            if (reqSeq === state.detailRequestSeq && state.view === "detail" && state.lotId === lotId) {
                showError("#detail-error", e.message);
                if (!state.detail) {
                    $("#detail-content").innerHTML = `<div class="notice notice-error">${esc(e.message)}</div>
                        <button class="btn btn-outline" type="button" data-go-list>返回项目列表</button>`;
                }
                if (e.status === 401) forceLogout("登录状态已失效，请重新登录");
            }
        } finally {
            // Only the newest request may clear the in-flight flag; an older response
            // finishing late must not let polling believe the newest fetch has ended.
            if (reqSeq === state.detailRequestSeq) state.refreshing = false;
        }
    }

    function canAuditCurrent() {
        return !!state.detail && !!state.me &&
            (state.me.role === "SUPERVISOR" ||
                (state.me.role === "PURCHASER" && state.detail.lot.manage));
    }

    async function loadAuditForDetail(expectedSeq) {
        if (!canAuditCurrent()) {
            if (expectedSeq === undefined || expectedSeq === state.detailRequestSeq) {
                state.audit = [];
                state.verify = null;
            }
            return;
        }
        try {
            const lotId = state.lotId;
            const results = await Promise.all([
                api(`/api/lots/${lotId}/audit`),
                api("/api/audit/verify")
            ]);
            if ((expectedSeq !== undefined && expectedSeq !== state.detailRequestSeq)
                || state.lotId !== lotId || state.view !== "detail") return;
            state.audit = results[0];
            state.verify = results[1];
            state.auditError = null;
        } catch (e) {
            if ((expectedSeq !== undefined && expectedSeq !== state.detailRequestSeq)
                || state.lotId !== lotId) return;
            state.audit = [];
            state.verify = null;
            state.auditError = e.message;
        }
    }

    function flowSteps(status) {
        const currentIndex = FLOW.findIndex(([code]) => code === status);
        return `<div class="flow-steps" aria-label="标段进度">` + FLOW.map(([code, label], index) => {
            let cls = "";
            if (status === "FAILED") {
                if (code === "PUBLISHED" || code === "OPENED") cls = "done";
                else if (code === "EVALUATED") cls = "failed";
            } else if (currentIndex > index) {
                cls = "done";
            } else if (currentIndex === index) {
                cls = "current";
            }
            return `<div class="flow-step ${cls}"><span class="dot">${status === "FAILED" && code === "EVALUATED" ? "!" : (index + 1)}</span>${esc(label)}</div>`;
        }).join("") + `</div>`;
    }

    function renderDetail() {
        const detail = state.detail;
        if (!detail) return;
        const { project, lot } = detail;
        const me = state.me;
        const canAudit = canAuditCurrent();
        const actions = [];
        let hint = "";
        if (lot.manage && lot.status === "DRAFT") {
            actions.push(`<button class="btn btn-outline" type="button" data-action="edit-draft">编辑草稿</button>`);
            actions.push(`<button class="btn btn-primary" type="button" data-action="publish-lot">发布招标</button>`);
            hint = "发布后投标截止时间、最高限价、公示期和评审规则全部冻结，不能再改。";
        } else if (lot.manage && lot.status === "PUBLICITY") {
            // awardable is computed by the server from DB UTC time; never trust the browser clock for this gate.
            const publicityEnded = !!lot.awardable;
            actions.push(`<button class="btn btn-accent" type="button" data-action="award-lot" ${publicityEnded ? "" : "disabled"}>${publicityEnded ? "公示期满 · 确认定标" : "公示期未满"}</button>`);
            hint = publicityEnded
                ? `公示期至 ${formatDateTime(lot.publicityEndAt)}，已届满。系统只能授予评审产生的第一中标候选人。`
                : `公示期至 ${formatDateTime(lot.publicityEndAt)}。按钮是否可用由服务器时间判定，到期后自动可用；即使绕过页面直接调用，服务器也会拒绝未满公示期的定标。`;
        } else if (lot.manage && (lot.status === "AWARDED" || lot.status === "FAILED")) {
            actions.push(`<button class="btn btn-primary" type="button" data-action="archive-lot">归档并生成快照</button>`);
            hint = lot.status === "AWARDED" ? "归档后将生成项目快照和 SHA-256 摘要，标段进入不可变状态。" : "流标标段可直接归档；归档后进入不可变状态。";
        } else if (me.role === "SUPERVISOR") {
            hint = "监管账号只读：可查看全部标段、审计时间线并校验全局审计链。";
        } else if (me.role === "SUPPLIER" && lot.status === "PUBLISHED" && lot.biddingOpen) {
            hint = "请用报价表单生成加密信封。平台在开标前只保存密文，不读取或展示你的报价。";
        } else if (me.role === "SUPPLIER" && lot.status === "PUBLISHED") {
            hint = "已到投标截止时间，等待系统自动开标。点击右上角“刷新状态”查看结果。";
        }
        const actionHtml = (actions.length || hint)
            ? `<div class="action-row">${actions.join("")}${hint ? `<p class="action-hint">${esc(hint)}</p>` : ""}</div>` : "";

        const hero = `
        <section class="detail-hero">
            <div>
                <p class="eyebrow">${esc(project.projectNo)} · 标段 ${esc(lot.lotNo)}</p>
                <h1 class="detail-title">${esc(lot.name)}</h1>
                <p class="detail-sub">采购人：${esc(project.purchaserOrgName)} · 地区：${esc(project.regionCode)}</p>
            </div>
            <div class="hero-side-info">
                ${statusBadge(lot.status)}
                <div class="hero-deadline">
                    <label>投标截止（本地时间）</label>
                    <strong>${formatDateTime(lot.bidDeadline)}</strong>
                </div>
            </div>
        </section>
        ${flowSteps(lot.status)}
        ${actionHtml}`;

        const projectPanel = `
        <section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">PROJECT & RULE</p><h2>项目与规则</h2></div></div>
            <div class="panel-body">
                <p class="panel-note">${esc(project.description || "未填写项目概况。")}</p>
                <div class="fact-boxes">
                    <div class="fact-box"><label>最高限价</label><strong class="mono">¥ ${formatYuan(lot.maxPriceCents)}</strong></div>
                    <div class="fact-box"><label>评审规则（发布后冻结）</label><strong class="mono" style="font-size:12px">${esc(lot.evaluationRule)}</strong><small>最低有效报价成交；同价按提交时间早者优先</small></div>
                    <div class="fact-box"><label>公示时长</label><strong>${lot.publicitySeconds} 秒</strong></div>
                    <div class="fact-box"><label>项目创建人账号 ID</label><strong class="mono">#${project.createdBy}</strong></div>
                    <div class="fact-box"><label>采购人</label><strong style="font-size:13px">${esc(project.purchaserOrgName)}</strong></div>
                    <div class="fact-box"><label>项目编号</label><strong class="mono" style="font-size:11px;line-height:1.7">${esc(project.projectNo)}</strong></div>
                </div>
                ${renderTimeStamps(lot)}
            </div>
        </section>`;

        let left = "";
        left += renderWinnerAndFailure(detail);
        left += renderOpeningPanel(detail);
        left += renderEvaluationPanel(detail);
        left += renderArchivePanel(detail);
        if (me.role === "SUPPLIER") {
            left += renderSupplierBidPanel(detail);
        }
        if (canAudit) {
            left += renderAuditPanel();
        }
        if (!left) {
            left = `<section class="panel"><div class="panel-body" style="padding-top:8px"><div class="bid-closed-note">该项目尚未进入公开结果阶段。开标后这里会展示开标记录与评审结果；在此之前，所有已提交的报价都只以密文保存。</div></div></section>`;
        }

        let right = projectPanel;
        if (me.role === "SUPPLIER" && state.detail.myBid && !(lot.status === "PUBLISHED" && lot.biddingOpen)) {
            right += `<section class="panel">
                <div class="panel-head"><div><p class="panel-kicker">MY SEALED BID</p><h2>我的投标回执</h2></div></div>
                <div class="panel-body">${renderReceipt(detail.myBid)}</div>
            </section>`;
        }

        $("#detail-content").innerHTML = hero + `<div class="two-col"><div class="stack">${left}</div><div class="stack">${right}</div></div>`;
        $("#detail-updated").textContent = state.lastUpdated
            ? `更新于 ${state.lastUpdated.toLocaleTimeString("zh-CN", { hour12: false })}` : "";
    }

    function renderTimeStamps(lot) {
        const items = [];
        if (lot.publishedAt) items.push(["发布招标", lot.publishedAt]);
        if (lot.openedAt) items.push(["开标完成", lot.openedAt]);
        if (lot.evaluatedAt) items.push(["评审完成", lot.evaluatedAt]);
        if (lot.publicityEndAt) items.push(["公示截止", lot.publicityEndAt]);
        if (lot.awardedAt) items.push(["定标时间", lot.awardedAt]);
        if (lot.archivedAt) items.push(["归档时间", lot.archivedAt]);
        if (!items.length) return "";
        return `<hr class="divider"><div class="fact-boxes">` + items.map(([label, value]) =>
            `<div class="fact-box"><label>${esc(label)}</label><strong style="font-size:13px">${formatDateTime(value)}</strong></div>`
        ).join("") + `</div>`;
    }

    function renderWinnerAndFailure(detail) {
        const { lot, winner } = detail;
        let html = "";
        if (lot.status === "FAILED") {
            html += `<div class="failure-banner"><strong>本项目流标</strong>${esc(lot.failureReason || "无有效投标")}。已提交的 ${detail.openingResults.length} 份密封文件按开标记录公示；无中标候选人，不能定标，可归档留存。</div>`;
        }
        if (winner && lot.status !== "FAILED") {
            const isAwarded = lot.status === "AWARDED" || lot.status === "ARCHIVED";
            html += `<div class="winner-banner">
                <span class="medal">${isAwarded ? "🏆" : "◈"}</span>
                <div><label>${isAwarded ? "中标人 · 已定标" : "第一中标候选人 · 公示中"}</label><strong>${esc(winner.supplierName)}</strong></div>
                <div class="winner-price"><label>${isAwarded ? "中标价" : "候选人报价"}</label><strong>¥ ${formatYuan(winner.priceCents)}</strong></div>
            </div>`;
        }
        return html;
    }

    function renderOpeningPanel(detail) {
        if (!detail.openingResults.length) return "";
        const rows = detail.openingResults.map((row) => {
            const invalid = row.outcome === "INVALID";
            return `<tr>
                <td><strong>${esc(row.supplierName)}</strong></td>
                <td class="money">${row.priceCents === null ? "—" : "¥ " + formatYuan(row.priceCents)}</td>
                <td><span class="${invalid ? "outcome-invalid" : "outcome-valid"}">${invalid ? "密封文件无效" : "解密成功"}</span>
                    ${row.reason ? `<div class="reason">${esc(row.reason)}</div>` : ""}</td>
            </tr>`;
        }).join("");
        return `<section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">OPENING RECORD · ${formatDateTime(detail.lot.openedAt)}</p><h2>开标记录</h2></div></div>
            <div class="panel-body flush"><div class="table-wrap"><table class="results-table">
                <thead><tr><th>投标人</th><th>开标报价</th><th>开标结论</th></tr></thead><tbody>${rows}</tbody>
            </table></div></div>
            <div class="panel-body" style="padding-top:13px"><p class="panel-note" style="margin:0">只开启截止前已提交且未撤回的当前版本；被取代的旧版本不参与开标。</p></div>
        </section>`;
    }

    function renderEvaluationPanel(detail) {
        if (!detail.evaluationResults.length) return "";
        const rows = detail.evaluationResults.map((row) => {
            const valid = row.outcome === "VALID";
            return `<tr class="${row.rankNo === 1 ? "top-rank" : ""}">
                <td>${row.rankNo === null ? "—" : `<span class="rank">${row.rankNo}</span>`}</td>
                <td><strong>${esc(row.supplierName)}</strong></td>
                <td class="money">${row.priceCents === null ? "—" : "¥ " + formatYuan(row.priceCents)}</td>
                <td><span class="${valid ? "outcome-valid" : "outcome-invalid"}">${valid ? "有效" : "无效"}</span></td>
                <td><div class="reason">${esc(row.reason || "报价未超过最高限价，进入价格排序")}</div></td>
            </tr>`;
        }).join("");
        return `<section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">AUTOMATIC EVALUATION · ${formatDateTime(detail.lot.evaluatedAt)}</p><h2>评审结果</h2></div></div>
            <div class="panel-body flush"><div class="table-wrap"><table class="results-table">
                <thead><tr><th>排名</th><th>投标人</th><th>评审报价</th><th>结论</th><th>依据</th></tr></thead><tbody>${rows}</tbody>
            </table></div></div>
            <div class="panel-body" style="padding-top:13px"><p class="panel-note" style="margin:0">规则 ${esc(detail.lot.evaluationRule)}：解密成功且 0 &lt; 报价 ≤ 最高限价者为有效；按报价升序、提交时间升序、投标 ID 升序排序。</p></div>
        </section>`;
    }

    function renderArchivePanel(detail) {
        if (!detail.archive) return "";
        return `<section class="panel"><div class="panel-head"><div><p class="panel-kicker">IMMUTABLE ARCHIVE</p><h2>归档快照</h2></div></div>
            <div class="panel-body"><div class="archive-box">
                <h3>标段已归档，业务数据不可再修改</h3>
                <p>快照包含项目、标段、开标记录、评审结果与归档时的审计链位置。管理员可以基于快照 JSON 重算摘要进行核对。</p>
                <div class="hash-box"><label>快照 SHA-256</label><code>${esc(detail.archive.snapshotSha256)}</code></div>
                <div class="hash-box"><label>归档前审计链头哈希</label><code>${esc(detail.archive.auditHeadHash)}</code></div>
                <p style="margin-top:9px">归档时间：${formatDateTime(detail.archive.createdAt)}</p>
            </div></div></section>`;
    }

    function receiptHtml(myBid) {
        if (!myBid) return "";
        const status = BID_STATUS_LABELS[myBid.status] || myBid.status;
        return `<div class="receipt-top"><strong>投标版本 v${myBid.currentVersion}</strong><span class="status-badge status-${myBid.status === "VALID" ? "awarded" : myBid.status === "INVALID" ? "failed" : "evaluated"}">${esc(status)}</span></div>
            <div class="receipt-meta">密封提交时间：${formatDateTime(myBid.submittedAt)}</div>
            <span class="hash" title="${esc(myBid.ciphertextSha256)}">密文 SHA-256：${esc(myBid.ciphertextSha256)}</span>`;
    }

    function renderReceipt(myBid) {
        if (!myBid) return `<div class="receipt-box empty">尚未提交投标，或投标记录不存在。</div>`;
        return `<div class="receipt-box">${receiptHtml(myBid)}</div>`;
    }

    function renderSupplierBidPanel(detail) {
        const { lot, myBid } = detail;
        if (lot.status !== "PUBLISHED") return "";
        if (!lot.biddingOpen) {
            return `<section class="panel"><div class="panel-head"><div><p class="panel-kicker">SEALED BIDDING</p><h2>投标</h2></div></div>
                <div class="panel-body"><div class="bid-closed-note">投标已截止或已到开标时点，不再接受新的密封提交。系统会自动开标、评审并进入公示，请点击右上角“刷新状态”。</div>
                    ${myBid ? `<div style="margin-top:14px">${renderReceipt(myBid)}</div>` : ""}</div></section>`;
        }
        const hasBid = !!myBid;
        const canWithdraw = myBid && myBid.status === "SEALED";
        const buttonLabel = hasBid ? "加密并重新提交（新版本）" : "加密并提交密封投标";
        const receipt = hasBid
            ? `<div class="receipt-box">${receiptHtml(myBid)}
                ${myBid.status === "WITHDRAWN" ? `<div class="receipt-meta" style="margin-top:5px">已撤回。你可以在截止前重新加密提交，系统会生成新的版本；旧版本永久保留但不参与开标。</div>` : ""}
                ${canWithdraw ? `<div style="margin-top:11px"><button class="btn btn-danger btn-sm" type="button" data-action="withdraw-bid">撤回到此版本（截止前）</button></div>` : ""}
              </div>`
            : `<div class="receipt-box empty">还没有密封投标。填写报价后，报价将在浏览器内加密，服务器只收到密文。</div>`;
        return `<section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">SEALED BIDDING · 截止 ${formatDateTime(lot.bidDeadline)}</p><h2>${hasBid ? "修改或重新密封投标" : "提交密封投标"}</h2></div></div>
            <div class="panel-body">
                <div class="secure-note"><span class="lock">▣</span><div>你的报价、交付天数和备注会在本浏览器内用随机 AES-256 密钥加密，再用开标公钥包装密钥。提交接口不接收明文报价；开标前页面只显示回执与密文哈希。</div></div>
                ${receipt}
                <form id="bid-form" class="bid-form" autocomplete="off">
                    <label class="field"><span>投标报价（元） <em>*</em></span>
                        <input id="bid-price" type="text" inputmode="decimal" placeholder="例如 8000.00" maxlength="20" required>
                        <small>最高限价 ¥ ${formatYuan(lot.maxPriceCents)}；超过限价会在评审时被判定无效。</small>
                    </label>
                    <label class="field"><span>交付期限（天）</span>
                        <input id="bid-days" type="number" min="1" max="3650" step="1" placeholder="可选，1–3650">
                    </label>
                    <label class="field field-full"><span>备注</span>
                        <textarea id="bid-remark" rows="2" maxlength="500" placeholder="可选，最多 500 字；也包含在密文中"></textarea>
                    </label>
                    <div class="bid-actions">
                        <button class="btn btn-primary" type="submit" id="bid-submit">${buttonLabel}</button>
                        <span class="muted small">${hasBid ? `当前有效回执为版本 v${myBid.currentVersion}。再提交会产生 v${myBid.currentVersion + 1}，旧版本仍保留用于审计。` : "每次点击生成新的版本与回执；网络异常时直接重试会复用同一个幂等键。"}</span>
                    </div>
                </form>
            </div>
        </section>`;
    }

    function auditSummary(action, detailsJson) {
        let d;
        try { d = JSON.parse(detailsJson); } catch (e) { return String(detailsJson || "").slice(0, 220); }
        const parts = [];
        const add = (key, formatter) => {
            if (d[key] !== undefined && d[key] !== null) parts.push(formatter(d[key]));
        };
        add("versionNo", (v) => `版本 v${v}`);
        add("priceCents", (v) => `报价 ¥${formatYuan(v)}`);
        add("winningPriceCents", (v) => `成交价 ¥${formatYuan(v)}`);
        add("candidatePriceCents", (v) => `候选人报价 ¥${formatYuan(v)}`);
        add("awardPriceCents", (v) => `中标价 ¥${formatYuan(v)}`);
        add("maxPriceCents", (v) => `最高限价 ¥${formatYuan(v)}`);
        add("outcome", (v) => `结果 ${v === "VALID" ? "有效" : v === "INVALID" ? "无效" : v === "DECRYPTED" ? "解密成功" : v}`);
        add("rankNo", (v) => `排名 ${v}`);
        add("reason", (v) => v);
        add("sealedBids", (v) => `密封投标 ${v} 份`);
        add("decrypted", (v) => `解密成功 ${v} 份`);
        add("invalid", (v) => `无效 ${v} 份`);
        add("validBids", (v) => `有效投标 ${v} 家`);
        add("invalidBids", (v) => `无效投标 ${v} 家`);
        add("publicitySeconds", (v) => `公示期 ${v} 秒`);
        add("winnerBidId", (v) => `中标候选人投标 #${v}`);
        add("bidId", (v) => `投标 #${v}`);
        add("ciphertextSha256", (v) => `密文哈希 ${shortHash(v)}`);
        add("snapshotSha256", (v) => `快照哈希 ${shortHash(v)}`);
        add("failureReason", (v) => v);
        if (Array.isArray(d.decisions)) parts.push(`评审明细 ${d.decisions.length} 条`);
        return parts.length ? parts.join(" · ") : String(detailsJson || "").slice(0, 160);
    }

    function renderAuditPanel() {
        let verifyHtml = "";
        if (state.auditError) {
            verifyHtml = `<span class="verify-result verify-bad">审计数据加载失败：${esc(state.auditError)}</span>`;
        } else if (state.verify) {
            verifyHtml = state.verify.valid
                ? `<span class="verify-result verify-ok">✓ 全局审计链有效 · ${state.verify.totalEntries} 条</span>`
                : `<span class="verify-result verify-bad">⚠ 审计链校验失败 · 断点序号 ${state.verify.brokenAtSeq}</span>`;
        }
        const timeline = state.audit && state.audit.length
            ? `<ol class="timeline">${state.audit.map((entry) => `
                <li class="timeline-item">
                    <div class="timeline-head">
                        <span class="timeline-action"><span class="timeline-seq">#${entry.seq}</span>${esc(ACTION_LABELS[entry.action] || entry.action)}</span>
                        <span class="timeline-time">${formatDateTime(entry.occurredAt)}</span>
                    </div>
                    <p class="timeline-details">${esc(auditSummary(entry.action, entry.detailsJson))}</p>
                    <p class="timeline-details" style="opacity:.72">操作人 ${esc(entry.actor)} · 条目哈希 ${shortHash(entry.entryHash)}</p>
                </li>`).join("")}</ol>`
            : `<p class="panel-note">暂无审计记录。</p>`;
        return `<section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">APPEND-ONLY AUDIT CHAIN</p><h2>审计时间线</h2></div></div>
            <div class="panel-body">
                <div class="audit-toolbar">${verifyHtml || '<span class="muted small">仅采购人所属组织与监管人员可见</span>'}<span class="muted small">只追加 · 哈希链 · 业务事务同提交</span></div>
                ${timeline}
            </div>
        </section>`;
    }

    // ------------------------------------------------------------ actions
    async function applyDetail(detail) {
        const reqSeq = ++state.detailRequestSeq;
        state.refreshing = false;
        state.detail = detail;
        state.lotId = detail.lot.id;
        state.lastUpdated = new Date();
        await loadAuditForDetail(reqSeq);
        if (reqSeq === state.detailRequestSeq) renderDetail();
    }

    async function handleAction(action, button) {
        if (action === "edit-draft") {
            openDraftModal(state.lotId);
            return;
        }
        if (action === "withdraw-bid") {
            if (!window.confirm("确认撤回当前密封投标？截止前可以重新提交，旧版本仍永久保留在审计中。")) return;
            if (button) button.disabled = true;
            try {
                const detail = await api(`/api/lots/${state.lotId}/bids/withdraw`, { method: "POST" });
                state.pendingSubmission = null;
                await applyDetail(detail);
                toast("投标已撤回，截止前可以重新密封提交。", "success");
            } catch (e) {
                if (button) button.disabled = false;
                toast(e.message, "error");
                await refreshDetail(false);
            }
            return;
        }
        const endpoints = {
            "publish-lot": [`/api/lots/${state.lotId}/publish`, "标段已发布，投标期开始；条款与规则已冻结。"],
            "award-lot": [`/api/lots/${state.lotId}/award`, "定标成功，已授予评审产生的第一中标候选人。"],
            "archive-lot": [`/api/lots/${state.lotId}/archive`, "归档完成，已生成不可变快照与 SHA-256 摘要。"]
        };
        const target = endpoints[action];
        if (!target) return;
        if (button) button.disabled = true;
        try {
            const detail = await api(target[0], { method: "POST" });
            await applyDetail(detail);
            toast(target[1], "success");
        } catch (e) {
            if (button) button.disabled = false;
            toast(e.message, "error");
            await refreshDetail(false);
        }
    }

    // ------------------------------------------------------------ sealed bid (WebCrypto)
    async function buildSealedEnvelope(payload) {
        if (!window.crypto || !window.crypto.subtle) {
            throw new Error("当前浏览器不支持 WebCrypto；请使用 Chrome/Edge 并通过 localhost 或 HTTPS 访问");
        }
        const keyInfo = await api("/api/seal/public-key");
        if (keyInfo.envelopeVersion !== "v1") throw new Error("不支持的密封信封版本：" + keyInfo.envelopeVersion);
        const publicKey = await window.crypto.subtle.importKey(
            "spki", base64ToBytes(keyInfo.publicKey).buffer,
            { name: "RSA-OAEP", hash: "SHA-256" }, false, ["encrypt"]
        );
        const dataKey = await window.crypto.subtle.generateKey(
            { name: "AES-GCM", length: 256 }, true, ["encrypt"]
        );
        const iv = window.crypto.getRandomValues(new Uint8Array(12));
        const plaintext = new TextEncoder().encode(JSON.stringify(payload));
        const ciphertext = await window.crypto.subtle.encrypt({ name: "AES-GCM", iv }, dataKey, plaintext);
        const rawDataKey = await window.crypto.subtle.exportKey("raw", dataKey);
        const wrappedKey = await window.crypto.subtle.encrypt({ name: "RSA-OAEP" }, publicKey, rawDataKey);
        return {
            keyId: keyInfo.keyId,
            wrappedKey: arrayBufferToBase64(wrappedKey),
            iv: arrayBufferToBase64(iv),
            ciphertext: arrayBufferToBase64(ciphertext)
        };
    }

    async function submitBidForm(form) {
        if (state.submitting) return;
        const lotId = state.lotId;
        const priceRaw = $("#bid-price").value;
        const daysRaw = $("#bid-days").value.trim();
        const remark = $("#bid-remark").value;
        let priceCents;
        try {
            priceCents = parseYuanToCents(priceRaw);
            if (daysRaw !== "") {
                if (!/^\d+$/.test(daysRaw)) throw new Error("交付期限必须是整数天数");
                const daysNumber = Number(daysRaw);
                if (daysNumber < 1 || daysNumber > 3650) throw new Error("交付期限必须在 1 到 3650 天之间");
            }
            if (remark.length > 500) throw new Error("备注不能超过 500 字");
        } catch (e) {
            toast(e.message, "error");
            return;
        }
        const payload = { priceCents };
        if (daysRaw !== "") payload.deliveryDays = Number(daysRaw);
        payload.remark = remark;
        const payloadJson = JSON.stringify(payload);
        const button = $("#bid-submit");
        state.submitting = true;
        if (button) { button.disabled = true; button.textContent = "正在浏览器内加密…"; }
        try {
            // Retrying the same unsubmitted payload after a network error reuses the same idempotency key and envelope.
            if (!state.pendingSubmission || state.pendingSubmission.lotId !== lotId
                || state.pendingSubmission.payloadJson !== payloadJson) {
                state.pendingSubmission = {
                    lotId,
                    payloadJson,
                    idempotencyKey: window.crypto.randomUUID(),
                    envelope: null
                };
            }
            if (!state.pendingSubmission.envelope) {
                state.pendingSubmission.envelope = await buildSealedEnvelope(payload);
            }
            if (button) button.textContent = "正在提交密封信封…";
            const receipt = await api(`/api/lots/${lotId}/bids`, {
                method: "POST",
                headers: { "Idempotency-Key": state.pendingSubmission.idempotencyKey },
                body: state.pendingSubmission.envelope
            });
            toast(`密封投标已提交：版本 v${receipt.versionNo}，回执哈希 ${shortHash(receipt.ciphertextSha256)}`, "success");
            const detail = await api(`/api/lots/${lotId}`);
            await applyDetail(detail);
            // Keep the pending envelope/key until both the POST is confirmed and the fresh detail is rendered.
            // If the follow-up GET fails on the network, the next click reuses the same key and envelope and cannot create v+1.
            state.pendingSubmission = null;
        } catch (e) {
            if (!e.network) {
                // A definitive server rejection means this pending idempotency attempt is finished.
                state.pendingSubmission = null;
            }
            toast(e.network ? `${e.message}。可直接重试，系统会复用同一幂等键。` : e.message, "error");
            if (e.status === 409 || e.status === 403 || e.status === 400) {
                state.pendingSubmission = null;
                await refreshDetail(false);
            }
        } finally {
            state.submitting = false;
            if ($("#bid-submit")) {
                $("#bid-submit").disabled = false;
                $("#bid-submit").textContent = state.detail?.myBid ? "加密并重新提交（新版本）" : "加密并提交密封投标";
            }
        }
    }

    // ------------------------------------------------------------ draft modal
    function openDraftModal(lotId) {
        const editing = !!lotId;
        $("#draft-form").reset();
        $("#draft-lot-id").value = lotId || "";
        $("#draft-title").textContent = editing ? "编辑采购项目草稿" : "新建采购项目";
        $("#draft-save").textContent = editing ? "保存草稿修改" : "保存草稿";
        if (editing && state.detail) {
            const { lot, project } = state.detail;
            $("#draft-name").value = lot.name;
            $("#draft-description").value = project.description || "";
            $("#draft-max-price").value = formatYuan(lot.maxPriceCents).replace(/,/g, "");
            $("#draft-deadline").value = toDateTimeLocalValue(lot.bidDeadline);
            $("#draft-publicity").value = lot.publicitySeconds;
        } else {
            const next = new Date(Date.now() + 10 * 60 * 1000);
            next.setSeconds(0, 0);
            $("#draft-deadline").value = toDateTimeLocalValue(next);
            $("#draft-publicity").value = 60;
        }
        state.modalOpen = true;
        setHidden("#draft-modal", false);
        window.setTimeout(() => $("#draft-name").focus(), 40);
    }

    function closeDraftModal() {
        state.modalOpen = false;
        setHidden("#draft-modal", true);
    }

    async function saveDraftFromForm(event) {
        event.preventDefault();
        const editingId = $("#draft-lot-id").value;
        let maxPriceCents;
        let bidDeadline;
        let publicitySeconds;
        try {
            maxPriceCents = parseYuanToCents($("#draft-max-price").value);
            bidDeadline = localInputToInstant($("#draft-deadline").value);
            const raw = $("#draft-publicity").value.trim();
            if (!/^\d+$/.test(raw)) throw new Error("公示期必须是整数秒");
            publicitySeconds = Number(raw);
            if (publicitySeconds < 1 || publicitySeconds > 31536000) throw new Error("公示期必须在 1 秒到 365 天之间");
        } catch (e) {
            toast(e.message, "error");
            return;
        }
        const body = {
            name: $("#draft-name").value.trim(),
            description: $("#draft-description").value,
            maxPriceCents,
            bidDeadline,
            publicitySeconds
        };
        const saveButton = $("#draft-save");
        saveButton.disabled = true;
        try {
            const detail = editingId
                ? await api(`/api/lots/${editingId}`, { method: "PUT", body })
                : await api("/api/lots", { method: "POST", body });
            closeDraftModal();
            if (!editingId) {
                state.lotId = detail.lot.id;
                state.view = "detail";
                state.pendingSubmission = null;
                setHidden("#list-view", true);
                setHidden("#detail-view", false);
                showError("#detail-error", "");
                window.scrollTo({ top: 0, behavior: "smooth" });
            }
            await applyDetail(detail);
            toast(editingId ? "草稿已保存。" : "草稿已创建。确认信息后点击“发布招标”。", "success");
        } catch (e) {
            toast(e.message, "error");
        } finally {
            saveButton.disabled = false;
        }
    }

    // ------------------------------------------------------------ polling & logout
    function startPolling() {
        window.setInterval(() => {
            if (document.hidden || state.view !== "detail" || !state.detail || state.refreshing || state.submitting || state.modalOpen) return;
            const active = document.activeElement;
            if (active && active.closest && active.closest("#bid-form")) return;
            const status = state.detail.lot.status;
            if (status === "DRAFT" || status === "ARCHIVED" || status === "FAILED") return;
            refreshDetail(false);
        }, 4500);
    }

    async function forceLogout(message) {
        clearSession();
        showLogin();
        if (message) {
            showError("#login-error", message);
            $("#login-error").hidden = false;
        }
    }

    // ------------------------------------------------------------ bindings
    function bindEvents() {
        $("#login-form").addEventListener("submit", async (event) => {
            event.preventDefault();
            const errorNode = $("#login-error");
            errorNode.hidden = true;
            const submit = $("#login-submit");
            submit.disabled = true;
            submit.textContent = "正在登录…";
            try {
                await signIn($("#login-username").value.trim(), $("#login-password").value);
                showApp();
                await loadLots();
            } catch (e) {
                errorNode.textContent = e.message || "登录失败";
                errorNode.hidden = false;
            } finally {
                submit.disabled = false;
                submit.textContent = "登录";
            }
        });

        document.querySelectorAll(".demo-account").forEach((button) => {
            button.addEventListener("click", () => {
                $("#login-username").value = button.dataset.user;
                $("#login-password").value = button.dataset.pass;
                $("#login-error").hidden = true;
            });
        });

        $("#logout-btn").addEventListener("click", () => {
            clearSession();
            showLogin();
        });
        $("#brand-home").addEventListener("click", showList);
        $("#back-btn").addEventListener("click", showList);
        $("#new-lot-btn").addEventListener("click", () => openDraftModal(null));
        $("#refresh-btn").addEventListener("click", async () => {
            const button = $("#refresh-btn");
            button.disabled = true;
            button.textContent = "刷新中…";
            await refreshDetail(false);
            button.disabled = false;
            button.textContent = "刷新状态";
        });

        $("#lots").addEventListener("click", (event) => {
            const button = event.target.closest("[data-open-lot]");
            if (button) openLot(Number(button.dataset.openLot));
        });

        $("#detail-content").addEventListener("click", (event) => {
            const goList = event.target.closest("[data-go-list]");
            if (goList) { showList(); return; }
            const button = event.target.closest("[data-action]");
            if (button) handleAction(button.dataset.action, button);
        });
        $("#detail-content").addEventListener("submit", (event) => {
            if (event.target && event.target.id === "bid-form") {
                event.preventDefault();
                submitBidForm(event.target);
            }
        });

        $("#draft-form").addEventListener("submit", saveDraftFromForm);
        $("#draft-close").addEventListener("click", closeDraftModal);
        $("#draft-cancel").addEventListener("click", closeDraftModal);
        $("#draft-modal").addEventListener("click", (event) => {
            if (event.target === $("#draft-modal")) closeDraftModal();
        });
        document.addEventListener("keydown", (event) => {
            if (event.key === "Escape" && state.modalOpen) closeDraftModal();
        });
    }

    async function boot() {
        bindEvents();
        startPolling();
        if (sessionStorage.getItem(AUTH_KEY)) {
            try {
                state.me = await api("/api/auth/me");
                showApp();
                await loadLots();
                return;
            } catch (e) {
                clearSession();
            }
        }
        showLogin();
    }

    document.addEventListener("DOMContentLoaded", boot);
})();
