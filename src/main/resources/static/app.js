(function () {
    "use strict";

    const AUTH_KEY = "jiaoyi.basic";
    const $ = (selector) => document.querySelector(selector);

    const STATUS_LABELS = {
        DRAFT: "草稿",
        PUBLISHED: "投标中",
        OPENED: "已开标",
        EXPERT_REVIEW: "专家评审",
        EVALUATED: "已评审",
        PUBLICITY: "候选人公示",
        AWARDED: "已定标",
        ARCHIVED: "已归档",
        FAILED: "流标"
    };
    const ROLE_LABELS = { PURCHASER: "采购人", SUPPLIER: "供应商", SUPERVISOR: "监管", EXPERT: "评审专家" };
    const BID_STATUS_LABELS = {
        PENDING: "待提交", SEALED: "已密封", WITHDRAWN: "已撤回",
        OPENED: "已开标", VALID: "有效投标", INVALID: "无效投标"
    };
    const BOND_TYPE_LABELS = { CASH: "现金保证金", GUARANTEE: "银行保函" };
    const BOND_STATUS_LABELS = {
        PENDING: "待生效/待处理", ACTIVE: "已生效", RELEASED: "已退还/解除", FORFEITED: "已没收", FAILED: "失败"
    };
    const ORDER_PURPOSE_LABELS = {
        ACTIVATE: "生效收款/开立", REFUND: "退还保证金", RELEASE: "解除保函", FORFEIT: "没收/索赔"
    };
    const ORDER_STATUS_LABELS = { PENDING: "待回调", SUCCEEDED: "已完成", FAILED: "失败" };
    const CASE_TYPE_LABELS = { OBJECTION: "异议", COMPLAINT: "投诉" };
    const CASE_STATUS_LABELS = { OPEN: "未决", REJECTED: "不成立/驳回", UPHELD: "成立" };
    const EXPERT_STATUS_LABELS = {
        PENDING: "独立评分中", READY: "评分齐备 · 待复核", RETURNED: "已退回重评", CONFIRMED: "复核已确认"
    };
    const EXPERT_ROLE_LABELS = {
        SCORER: "评分专家", REVIEWER: "复核专家", SUPERVISOR: "监管只读", PURCHASER: "采购人进度"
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
        LOT_ARCHIVED: "归档并生成快照",
        BID_BOND_CREATED: "申请投标担保",
        BID_BOND_ACTIVATED: "担保生效",
        BOND_ACTIVATION_FAILED: "担保生效失败",
        BOND_SETTLEMENT_REQUESTED: "创建担保结算单",
        BOND_RELEASED: "担保已退还/解除",
        BOND_FORFEITED: "担保已没收",
        BOND_SETTLEMENT_FAILED: "担保结算失败",
        ANNOUNCEMENT_PUBLISHED: "发布公告",
        OBJECTION_FILED: "提交异议",
        COMPLAINT_FILED: "提交投诉",
        OBJECTION_DECIDED: "处理异议",
        COMPLAINT_DECIDED: "处理投诉",
        LOT_TERMINATED: "终止采购",
        EXPERT_PANEL_CONFIGURED: "配置专家评审面板",
        EXPERT_REVIEW_STARTED: "开始专家评审",
        EXPERT_SCORES_SUBMITTED: "专家提交评分",
        EXPERT_REVIEW_READY: "专家评分齐备",
        EXPERT_REVIEW_RETURNED: "退回专家重新评分",
        EXPERT_REVIEW_CONFIRMED: "复核确认专家评分",
        TENDER_ATTACHMENT_ADDED: "上传招标文件",
        TENDER_ATTACHMENT_REMOVED: "删除招标文件",
        BID_ATTACHMENT_UPLOADED: "上传投标文件",
        BID_ATTACHMENT_OPENED: "开标校验投标文件",
        RECONCILIATION_COMPLETED: "完成通道对账"
    };
    const FLOW_BASE = [
        ["PUBLISHED", "发布"], ["OPENED", "开标"], ["EVALUATED", "评审"],
        ["PUBLICITY", "公示"], ["AWARDED", "定标"], ["ARCHIVED", "归档"]
    ];
    const FLOW_EXPERT = [
        ["PUBLISHED", "发布"], ["OPENED", "开标"], ["EXPERT_REVIEW", "专家评审"], ["EVALUATED", "复核"],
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
        detailRequestSeq: 0,
        context: {
            bonds: [], objections: [], announcements: [], expertReview: null,
            attachments: { tenderAttachments: [], bidAttachments: [], myBidAttachment: null }
        },
        expertUsers: null,
        supervision: {
            summary: null, page: 0, size: 10, total: 0,
            filters: { status: "", keyword: "", from: "", to: "" }
        }
    };

    // ------------------------------------------------------------ 辅助函数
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

    function formatFileSize(bytes) {
        if (bytes === null || bytes === undefined) return "—";
        const size = Number(bytes);
        if (!Number.isFinite(size) || size < 1024) return `${size} B`;
        if (size < 1024 * 1024) return `${(size / 1024).toFixed(1)} KB`;
        return `${(size / 1024 / 1024).toFixed(1)} MB`;
    }

    function bytesToHex(buffer) {
        return Array.from(new Uint8Array(buffer))
            .map((value) => value.toString(16).padStart(2, "0"))
            .join("");
    }

    async function sha256Hex(buffer) {
        if (!window.crypto || !window.crypto.subtle) {
            throw new Error("当前浏览器不支持 WebCrypto；请使用 Chrome/Edge 并通过 localhost 或 HTTPS 访问");
        }
        return bytesToHex(await window.crypto.subtle.digest("SHA-256", buffer));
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

    // ------------------------------------------------------------ API 与认证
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

    // 对“当前角色可能看不到、尚未生成或尚未轮到的模块”做降级加载；401 仍必须退出登录。
    async function optionalApi(path, fallback) {
        try {
            return await api(path);
        } catch (e) {
            if (e.status === 401) throw e;
            if (e.status === 403 || e.status === 404 || e.status === 409) return fallback;
            throw e;
        }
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
        state.context = {
            bonds: [], objections: [], announcements: [], expertReview: null,
            attachments: { tenderAttachments: [], bidAttachments: [], myBidAttachment: null }
        };
        state.expertUsers = null;
        state.supervision.summary = null;
        state.supervision.total = 0;
        state.supervision.page = 0;
        state.supervision.filters = { status: "", keyword: "", from: "", to: "" };
        if ($("#supervision-filter-form")) $("#supervision-filter-form").reset();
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
        $("#supervisor-panel").hidden = state.me.role !== "SUPERVISOR";
    }

    // ------------------------------------------------------------ 列表视图
    async function loadLots() {
        const seq = ++state.listRequestSeq;
        if (state.view === "list") showError("#list-error", "");
        if (state.me.role === "SUPERVISOR") {
            await loadSupervision(seq);
            return;
        }
        try {
            const lots = await api("/api/lots");
            // 响应较慢的列表请求不得把用户从期间已打开的详情视图中拉走。
            if (seq !== state.listRequestSeq || state.view !== "list") return;
            state.lots = lots;
            renderList();
        } catch (e) {
            if (seq !== state.listRequestSeq || state.view !== "list") return;
            showError("#list-error", e.message);
            if (e.status === 401) forceLogout("登录状态已失效，请重新登录");
        }
    }

    function supervisionQuery() {
        const s = state.supervision;
        const params = new URLSearchParams();
        params.set("page", String(s.page));
        params.set("size", String(s.size));
        if (s.filters.status) params.set("status", s.filters.status);
        if (s.filters.keyword) params.set("keyword", s.filters.keyword);
        if (s.filters.from) params.set("from", s.filters.from);
        if (s.filters.to) params.set("to", s.filters.to);
        return params.toString();
    }

    async function loadSupervision(seq) {
        try {
            const results = await Promise.all([
                api("/api/supervision/summary"),
                api("/api/supervision/lots?" + supervisionQuery())
            ]);
            if (seq !== state.listRequestSeq || state.view !== "list") return;
            const summary = results[0];
            const page = results[1];
            state.supervision.summary = summary;
            state.supervision.total = page.total || 0;
            state.lots = (page.items || []).map((item) => ({
                lotId: item.lotId,
                projectId: item.projectId,
                projectNo: item.projectNo,
                name: item.lotName,
                description: `${item.projectName}${item.awardedSupplierName ? " · 中标：" + item.awardedSupplierName : ""}`,
                status: item.status,
                maxPriceCents: item.maxPriceCents,
                bidDeadline: item.bidDeadline,
                purchaserOrgName: item.purchaserOrgName,
                winningPriceCents: item.awardPriceCents ?? null,
                manage: false
            }));
            renderSupervisionSummary();
            renderList();
            renderSupervisionPager();
        } catch (e) {
            if (seq !== state.listRequestSeq || state.view !== "list") return;
            showError("#list-error", e.message);
            if (e.status === 401) forceLogout("登录状态已失效，请重新登录");
        }
    }

    function renderSupervisionSummary() {
        const s = state.supervision.summary;
        if (!s) return;
        const statusCounts = s.lotsByStatus || {};
        const items = [
            ["标段总数", s.totalLots],
            ["已定标", s.awardedLots],
            ["有效担保", `${s.activeBonds} 笔 / ¥ ${formatYuan(s.activeBondAmountCents)}`],
            ["阻断案件（未决/成立）", s.blockingCases],
            ["待复核专家评审", s.readyExpertReviews],
            ["最高限价合计", `¥ ${formatYuan(s.totalMaxPriceCents)}`]
        ];
        const chips = Object.keys(statusCounts).filter((k) => statusCounts[k] > 0)
            .map((k) => `${STATUS_LABELS[k] || k} ${statusCounts[k]}`).join(" · ");
        $("#supervision-summary").innerHTML = items.map(([label, value]) =>
            `<div class="summary-card"><label>${esc(label)}</label><strong>${esc(value)}</strong></div>`
        ).join("") + (chips ? `<p class="summary-chips muted small">${esc(chips)}</p>` : "");
    }

    function renderSupervisionPager() {
        const s = state.supervision;
        const pager = $("#supervision-pager");
        if (!pager) return;
        const pages = Math.max(1, Math.ceil(s.total / s.size));
        pager.hidden = s.total <= s.size;
        $("#sup-page-info").textContent = `第 ${s.page + 1} / ${pages} 页 · 共 ${s.total} 条`;
        $("#sup-prev").disabled = s.page <= 0;
        $("#sup-next").disabled = s.page + 1 >= pages;
    }

    async function downloadCsv(path, filename) {
        const token = sessionStorage.getItem(AUTH_KEY);
        const res = await fetch(path, { headers: token ? { Authorization: "Basic " + token } : {} });
        if (!res.ok) {
            const text = await res.text();
            let message = `导出失败（HTTP ${res.status}）`;
            try { message = JSON.parse(text).message || message; } catch (ignored) { /* 保留默认提示 */ }
            throw new Error(message);
        }
        const blob = await res.blob();
        const url = URL.createObjectURL(blob);
        const link = document.createElement("a");
        link.href = url;
        link.download = filename;
        document.body.appendChild(link);
        link.click();
        link.remove();
        window.setTimeout(() => URL.revokeObjectURL(url), 1000);
    }

    async function submitReconciliation() {
        const raw = $("#recon-json").value.trim();
        if (!raw) {
            toast("请先粘贴对账 JSON", "error");
            return;
        }
        let body;
        try {
            body = JSON.parse(raw);
        } catch (e) {
            toast("对账 JSON 格式不正确", "error");
            return;
        }
        const button = $("#recon-submit");
        button.disabled = true;
        try {
            const batch = await api("/api/finance/reconciliations", { method: "POST", body });
            const counts = {};
            (batch.items || []).forEach((item) => {
                counts[item.classification] = (counts[item.classification] || 0) + 1;
            });
            $("#recon-result").innerHTML = `<div class="notice notice-ok">对账批次 #${esc(batch.id)} · 内部 ${batch.totalInternal} 笔 / 外部 ${batch.totalExternal} 笔 · 一致 ${batch.matchedCount} 笔 · 差异 ${batch.diffCount} 笔</div>
                <p class="muted small">${Object.keys(counts).map((k) => `${esc(k)} ${counts[k]}`).join(" · ")}</p>
                <div class="table-wrap"><table class="results-table"><thead><tr><th>订单号</th><th>分类</th><th>内部</th><th>外部</th><th>说明</th></tr></thead><tbody>
                ${(batch.items || []).map((item) => `<tr><td class="mono">${esc(item.orderNo)}</td><td>${esc(item.classification)}</td><td>${esc(item.internalStatus || "—")} / ${item.internalAmountCents ?? "—"}</td><td>${esc(item.externalStatus || "—")} / ${item.externalAmountCents ?? "—"}</td><td>${esc(item.detail || "")}</td></tr>`).join("")}
                </tbody></table></div>`;
            toast("对账批次已保存。", "success");
        } catch (e) {
            toast(e.message, "error");
        } finally {
            button.disabled = false;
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
        state.context = {
            bonds: [], objections: [], announcements: [], expertReview: null,
            attachments: { tenderAttachments: [], bidAttachments: [], myBidAttachment: null }
        };
        state.view = "detail";
        setHidden("#list-view", true);
        setHidden("#detail-view", false);
        $("#detail-content").innerHTML = '<div class="loading-note">正在加载标段…</div>';
        showError("#detail-error", "");
        await refreshDetail(true);
        window.scrollTo({ top: 0, behavior: "smooth" });
    }

    // ------------------------------------------------------------ 详情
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
            await loadDetailContext(lotId, reqSeq, detail);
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
            // 只有最新的请求才能清除“请求进行中”标记；较早的响应
            // 若迟到完成，不得让轮询误以为最新一次请求已经结束。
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

    async function loadDetailContext(lotId, expectedSeq, detail) {
        if (!detail || !state.me) return;
        const me = state.me;
        const lot = detail.lot;
        const canSeeBonds = me.role === "SUPERVISOR"
            || (me.role === "PURCHASER" && lot.manage) || me.role === "SUPPLIER";
        const canSeeObjections = (me.role === "SUPERVISOR"
            || (me.role === "PURCHASER" && lot.manage) || me.role === "SUPPLIER") && lot.status !== "DRAFT";
        const canSeeExpert = lot.evaluationRule === "EXPERT_SCORE_V1"
            && ["EXPERT_REVIEW", "EVALUATED", "PUBLICITY", "AWARDED", "ARCHIVED", "FAILED"].includes(lot.status)
            && (me.role === "EXPERT" || me.role === "SUPERVISOR"
                || (me.role === "PURCHASER" && lot.manage));
        try {
            const values = await Promise.all([
                canSeeBonds ? optionalApi(`/api/lots/${lotId}/bonds`, []) : Promise.resolve([]),
                canSeeObjections ? optionalApi(`/api/lots/${lotId}/objections`, []) : Promise.resolve([]),
                optionalApi("/api/public/announcements", []).then((list) =>
                    (Array.isArray(list) ? list : []).filter((item) => item.lotId === lotId)),
                canSeeExpert ? optionalApi(`/api/lots/${lotId}/expert-review`, null) : Promise.resolve(null),
                optionalApi(`/api/lots/${lotId}/attachments`,
                    { tenderAttachments: [], bidAttachments: [], myBidAttachment: null })
            ]);
            if (expectedSeq !== state.detailRequestSeq || state.lotId !== lotId || state.view !== "detail") return;
            state.context = {
                bonds: values[0] || [],
                objections: values[1] || [],
                announcements: values[2] || [],
                expertReview: values[3] || null,
                attachments: values[4] || { tenderAttachments: [], bidAttachments: [], myBidAttachment: null }
            };
        } catch (e) {
            if (e.status === 401) throw e;
            // 上下文模块是辅助面板，加载失败不覆盖已展示的标段详情。
        }
    }

    function flowSteps(status, evaluationRule) {
        const flow = evaluationRule === "EXPERT_SCORE_V1" ? FLOW_EXPERT : FLOW_BASE;
        const currentIndex = flow.findIndex(([code]) => code === status);
        return `<div class="flow-steps" aria-label="标段进度">` + flow.map(([code, label], index) => {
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
            // awardable 由服务端根据数据库 UTC 时间计算；绝不可信任浏览器时钟来决定此按钮是否可用。
            const blocking = lot.blockingCaseCount || 0;
            if (blocking > 0) {
                actions.push(`<button class="btn btn-accent" type="button" data-action="award-lot" disabled>存在阻断异议/投诉</button>`);
                if (state.context.objections.some((item) => item.status === "UPHELD")) {
                    actions.push(`<button class="btn btn-danger" type="button" data-action="terminate-lot">终止采购并流标</button>`);
                }
                hint = `存在 ${blocking} 件未决或已成立的异议/投诉，定标门已阻断。驳回全部阻断案件后才能定标；已成立时只能终止采购后归档。`;
            } else {
                const publicityEnded = !!lot.awardable;
                actions.push(`<button class="btn btn-accent" type="button" data-action="award-lot" ${publicityEnded ? "" : "disabled"}>${publicityEnded ? "公示期满 · 确认定标" : "公示期未满"}</button>`);
                hint = publicityEnded
                    ? `公示期至 ${formatDateTime(lot.publicityEndAt)}，已届满且无阻断案件。系统只能授予评审产生的第一中标候选人。`
                    : `公示期至 ${formatDateTime(lot.publicityEndAt)}。按钮是否可用由服务器时间判定，到期后自动可用；即使绕过页面直接调用，服务器也会拒绝未满公示期的定标。`;
            }
        } else if (lot.manage && (lot.status === "AWARDED" || lot.status === "FAILED")) {
            actions.push(`<button class="btn btn-primary" type="button" data-action="archive-lot">归档并生成快照</button>`);
            hint = lot.status === "AWARDED" ? "归档后将生成项目快照和 SHA-256 摘要，标段进入不可变状态。" : "流标标段可直接归档；归档后进入不可变状态。";
        } else if (me.role === "SUPERVISOR") {
            hint = "监管账号只读：可查看标段、担保、公告异议、专家评审、审计时间线，并在列表页查询导出与对账。";
        } else if (me.role === "EXPERT") {
            hint = lot.status === "EXPERT_REVIEW"
                ? "你只能看到分配给自己的专家任务；评分专家之间互不可见原始分值。"
                : "专家账号只读，评审结束后的结果以正式公告和评审记录为准。";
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
        ${flowSteps(lot.status, lot.evaluationRule)}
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
        left += renderAttachmentsPanel(detail);
        left += renderWinnerAndFailure(detail);
        left += renderOpeningPanel(detail);
        left += renderEvaluationPanel(detail);
        left += renderExpertPanel(detail);
        left += renderObjectionPanel(detail);
        left += renderAnnouncementPanel(detail);
        left += renderFinancePanel(detail);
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

    function renderAttachmentsPanel(detail) {
        const { lot } = detail;
        const me = state.me;
        const fileState = (state.context && state.context.attachments)
            || { tenderAttachments: [], bidAttachments: [], myBidAttachment: null };
        const tenders = Array.isArray(fileState.tenderAttachments) ? fileState.tenderAttachments : [];
        const bids = Array.isArray(fileState.bidAttachments) ? fileState.bidAttachments : [];
        const canManageTender = me.role === "PURCHASER" && lot.manage && lot.status === "DRAFT";
        let html = "";
        if (tenders.length || canManageTender) {
            const rows = tenders.length
                ? `<div class="attachment-list">${tenders.map((item) => {
                    const pendingAttachment = item.status === "PENDING";
                    return `<div class="attachment-row">
                        <div class="attachment-name"><strong>${esc(item.originalName)}</strong>
                            <span class="muted small">${pendingAttachment ? "未完成 · " : ""}${formatFileSize(item.sizeBytes)} · ${formatDateTime(item.createdAt)}</span></div>
                        <div class="attachment-actions">
                            ${pendingAttachment ? "" : `<button class="btn btn-outline btn-sm" type="button" data-action="download-attachment" data-attachment-id="${item.id}">下载</button>`}
                            ${canManageTender ? `<button class="btn btn-danger btn-sm" type="button" data-action="delete-tender-attachment" data-attachment-id="${item.id}">${pendingAttachment ? "取消上传" : "删除"}</button>` : ""}
                        </div>
                    </div>`;
                }).join("")}</div>`
                : `<p class="panel-note">暂无招标文件。</p>`;
            html += `<section class="panel">
                <div class="panel-head"><div><p class="panel-kicker">TENDER DOCUMENTS</p><h2>招标文件</h2></div></div>
                <div class="panel-body">
                    ${rows}
                    ${canManageTender ? `<form id="tender-upload-form" class="inline-form attachment-upload-form" autocomplete="off">
                        <label class="field"><span>上传招标文件（单个 ≤100MB）</span>
                            <input id="tender-file" type="file" accept=".pdf,.docx,.xlsx,.zip,.png,.jpg,.jpeg" required>
                        </label>
                        <button class="btn btn-primary btn-sm" type="submit">上传招标文件</button>
                    </form>` : ""}
                    <p class="panel-note">${canManageTender ? "草稿期可上传或删除；发布后招标文件冻结，仅可下载。" : "招标文件随标段发布冻结，仅可下载。"} 本地 MinIO 演示。</p>
                </div>
            </section>`;
        }
        if (bids.length) {
            const rows = bids.map((item) => `<div class="attachment-row">
                <div class="attachment-name"><strong>${esc(item.originalName)}</strong>
                    <span class="muted small">${esc(item.supplierName || "")} · ${formatFileSize(item.sizeBytes)} · 开标校验通过</span></div>
                <div class="attachment-actions">
                    <button class="btn btn-outline btn-sm" type="button" data-action="download-attachment" data-attachment-id="${item.id}">下载并解密</button>
                </div>
            </div>`).join("");
            html += `<section class="panel">
                <div class="panel-head"><div><p class="panel-kicker">SEALED BID DOCUMENTS</p><h2>投标文件</h2></div></div>
                <div class="panel-body">
                    <div class="attachment-list">${rows}</div>
                    <p class="panel-note">投标文件在浏览器内加密后上传，仅授权账号可取得下载凭证与解密参数；下载后在浏览器内解密并校验 SHA-256。本地 MinIO 演示。</p>
                </div>
            </section>`;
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
            <div class="panel-body" style="padding-top:13px"><p class="panel-note" style="margin:0">${detail.lot.evaluationRule === "EXPERT_SCORE_V1"
                ? "规则 EXPERT_SCORE_V1：三名专家对有效投标独立评分，复核确认后按总分降序；同分按报价、提交时间、投标 ID 排序。"
                : "规则 LOWEST_PRICE_V1：解密成功且 0 &lt; 报价 ≤ 最高限价者为有效；按报价升序、提交时间升序、投标 ID 升序排序。"}</p></div>
        </section>`;
    }

    function renderFinancePanel(detail) {
        const me = state.me;
        const lot = detail.lot;
        const bonds = state.context.bonds || [];
        const visible = me.role === "SUPPLIER" || me.role === "SUPERVISOR"
            || (me.role === "PURCHASER" && lot.manage);
        if (!visible) return "";
        const required = lot.bidBondCents || 0;
        if (required <= 0 && !bonds.length) return "";
        let content = "";
        if (required <= 0) {
            content += `<p class="panel-note">本标段未要求投标担保。</p>`;
        } else {
            const myBond = bonds.find((bond) => bond.supplierOrgId === me.orgId);
            const activeBond = myBond && myBond.status === "ACTIVE";
            content += `<div class="fact-boxes">
                <div class="fact-box"><label>投标担保要求</label><strong>¥ ${formatYuan(required)}</strong><small>金额由标段冻结要求决定，客户端不能自定。</small></div>
                <div class="fact-box"><label>可选类型</label><strong style="font-size:13px">现金保证金 / 银行保函</strong><small>必须等待通道验签回调生效后方可投标。</small></div>
            </div>`;
            if (me.role === "SUPPLIER" && lot.status === "PUBLISHED" && lot.biddingOpen && !myBond) {
                content += `<form id="bond-form" class="inline-form" autocomplete="off">
                    <label class="field"><span>担保类型</span>
                        <select id="bond-type"><option value="CASH">现金保证金</option><option value="GUARANTEE">银行保函</option></select>
                    </label>
                    <label class="field"><span>保函有效期（仅保函，本地时间）</span>
                        <input id="bond-valid-until" type="datetime-local" step="1">
                    </label>
                    <button class="btn btn-primary btn-sm" type="submit">申请担保（¥ ${formatYuan(required)}）</button>
                </form>`;
            }
            if (me.role === "SUPPLIER" && lot.status === "PUBLISHED" && lot.biddingOpen && !activeBond) {
                content += `<div class="secure-note"><span class="lock">!</span><div>当前没有已生效担保，提交新投标会被系统拒绝；待渠道回调成功后刷新状态。</div></div>`;
            }
        }
        if (!bonds.length) {
            if (required > 0) content += `<p class="panel-note">暂无担保记录。</p>`;
        } else {
            let hasSimulatableOrder = false;
            const rows = bonds.map((bond) => {
                const orders = (bond.orders || []).map((order) => {
                    const canSimulate = me.role === "SUPPLIER" && bond.supplierOrgId === me.orgId
                        && order.purpose === "ACTIVATE" && order.status === "PENDING" && lot.biddingOpen;
                    if (canSimulate) hasSimulatableOrder = true;
                    return `<div class="order-line">
                        <span class="mono">${esc(order.orderNo)}</span> · ${esc(ORDER_PURPOSE_LABELS[order.purpose] || order.purpose)}
                        · ${esc(ORDER_STATUS_LABELS[order.status] || order.status)}
                        ${order.failureReason ? `<span class="reason">（${esc(order.failureReason)}）</span>` : ""}
                        ${canSimulate ? `<button class="btn btn-outline btn-sm" type="button" data-action="simulate-bond-success" data-order-no="${esc(order.orderNo)}">模拟渠道成功</button>` : ""}
                    </div>`;
                }).join("");
                const canForfeit = me.role === "PURCHASER" && lot.manage && lot.status === "AWARDED"
                    && bond.status === "ACTIVE" && lot.awardedSupplierOrgId === bond.supplierOrgId;
                return `<tr>
                    <td><strong>${esc(bond.supplierName)}</strong><div class="muted small">${esc(bond.bondNo)}</div></td>
                    <td>${esc(BOND_TYPE_LABELS[bond.bondType] || bond.bondType)}</td>
                    <td class="money">¥ ${formatYuan(bond.amountCents)}</td>
                    <td>${esc(BOND_STATUS_LABELS[bond.status] || bond.status)}${bond.validUntil ? `<div class="muted small">有效期至 ${formatDateTime(bond.validUntil)}</div>` : ""}</td>
                    <td>${orders || '<span class="muted">暂无订单</span>'}${canForfeit ? `<div style="margin-top:7px"><button class="btn btn-danger btn-sm" type="button" data-action="forfeit-bond" data-bond-id="${bond.id}">没收/索赔中标担保</button></div>` : ""}</td>
                </tr>`;
            }).join("");
            if (hasSimulatableOrder) {
                content += `<div class="notice notice-warn">模拟渠道成功仅用于演示，不代表真实到账。</div>`;
            }
            content += `<div class="table-wrap"><table class="results-table">
                <thead><tr><th>供应商 / 担保</th><th>类型</th><th>金额</th><th>状态</th><th>订单</th></tr></thead>
                <tbody>${rows}</tbody></table></div>`;
        }
        return `<section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">BID BOND & SETTLEMENT</p><h2>投标担保与结算</h2></div></div>
            <div class="panel-body">${content}</div>
        </section>`;
    }

    function renderAnnouncementPanel(detail) {
        const list = state.context.announcements || [];
        if (!list.length) return "";
        return `<section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">PUBLIC ANNOUNCEMENTS</p><h2>项目公告</h2></div></div>
            <div class="panel-body">${list.map((item) => `<details class="announcement-box">
                <summary><strong>${esc(item.title)}</strong><span class="muted small">${formatDateTime(item.publishedAt)}</span></summary>
                <pre class="announcement-content">${esc(item.content)}</pre>
            </details>`).join("")}</div>
        </section>`;
    }

    function renderObjectionPanel(detail) {
        const me = state.me;
        const lot = detail.lot;
        const canView = me.role === "SUPERVISOR" || (me.role === "PURCHASER" && lot.manage)
            || me.role === "SUPPLIER";
        if (!canView || lot.status === "DRAFT") return "";
        const cases = state.context.objections || [];
        const canFile = me.role === "SUPPLIER" && lot.status === "PUBLICITY";
        let content = "";
        if (cases.length) {
            content += `<div class="case-list">${cases.map((item) => {
                const canDecide = item.status === "OPEN" && (
                    (item.caseType === "OBJECTION" && me.role === "PURCHASER" && lot.manage)
                    || (item.caseType === "COMPLAINT" && me.role === "SUPERVISOR")
                );
                return `<article class="case-card">
                    <div class="case-head"><strong>${esc(CASE_TYPE_LABELS[item.caseType] || item.caseType)} · ${esc(item.title)}</strong>
                        <span class="status-badge status-${item.status === "OPEN" ? "publicity" : item.status === "UPHELD" ? "failed" : "archived"}">${esc(CASE_STATUS_LABELS[item.status] || item.status)}</span></div>
                    <p class="case-body">${esc(item.content)}</p>
                    <p class="muted small">提交人：${esc(item.supplierName)} · ${formatDateTime(item.createdAt)}${item.decisionNote ? ` · 处理意见：${esc(item.decisionNote)}` : ""}</p>
                    ${canDecide ? `<div class="case-actions">
                        <button class="btn btn-outline btn-sm" type="button" data-action="decide-case" data-case-id="${item.id}" data-decision="REJECTED">驳回 / 不成立</button>
                        <button class="btn btn-danger btn-sm" type="button" data-action="decide-case" data-case-id="${item.id}" data-decision="UPHELD">认定成立</button>
                    </div>` : ""}
                </article>`;
            }).join("")}</div>`;
        } else {
            content += `<p class="panel-note">暂无${me.role === "SUPPLIER" ? "我的" : ""}异议或投诉记录。</p>`;
        }
        if (canFile) {
            content += `<form id="objection-form" class="stacked-form" autocomplete="off">
                <div class="inline-form">
                    <label class="field"><span>类型</span>
                        <select id="objection-type"><option value="OBJECTION">异议（采购人处理）</option><option value="COMPLAINT">投诉（监管处理）</option></select>
                    </label>
                    <label class="field"><span>标题</span><input id="objection-title" type="text" maxlength="200" placeholder="简要标题" required></label>
                </div>
                <label class="field"><span>具体内容</span><textarea id="objection-content" rows="2" maxlength="2000" placeholder="请说明事实、理由与请求" required></textarea></label>
                <button class="btn btn-primary btn-sm" type="submit">提交公示期异议/投诉</button>
            </form>`;
        }
        return `<section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">OBJECTIONS & COMPLAINTS</p><h2>异议与投诉</h2></div></div>
            <div class="panel-body">${content}</div>
        </section>`;
    }

    function renderExpertPanel(detail) {
        const view = state.context.expertReview;
        if (!view) return "";
        const lot = detail.lot;
        const statusLabel = EXPERT_STATUS_LABELS[view.reviewStatus] || view.reviewStatus;
        const roleLabel = EXPERT_ROLE_LABELS[view.myAssignmentRole] || view.myAssignmentRole;
        let content = `<div class="fact-boxes">
            <div class="fact-box"><label>当前轮次 / 状态</label><strong>第 ${view.roundNo} 轮 · ${esc(statusLabel)}</strong></div>
            <div class="fact-box"><label>评分进度</label><strong>${view.submittedCount} / ${view.scorerCount} 名专家已提交</strong></div>
            <div class="fact-box"><label>我的身份</label><strong>${esc(roleLabel)}</strong></div>
            <div class="fact-box"><label>标段阶段</label><strong>${esc(STATUS_LABELS[view.lotStatus] || view.lotStatus)}</strong></div>
        </div>`;
        if (view.returnReason && view.reviewStatus !== "PENDING") {
            content += `<div class="notice notice-error">上次退回原因：${esc(view.returnReason)}</div>`;
        }
        if (view.myAssignmentRole === "SCORER" && view.reviewStatus === "PENDING" && !view.myScored
            && lot.status === "EXPERT_REVIEW") {
            const rows = (view.validBids || []).map((bid) => `<tr>
                <td><strong>${esc(bid.supplierName)}</strong></td>
                <td class="money">¥ ${formatYuan(bid.priceCents)}</td>
                <td><input class="expert-score-input" type="number" min="0" max="100" step="1" data-bid-id="${bid.bidId}" aria-label="${esc(bid.supplierName)} 评分" required></td>
            </tr>`).join("");
            content += `<form id="expert-score-form" data-round-no="${view.roundNo}" class="stacked-form" autocomplete="off">
                <div class="secure-note"><span class="lock">◇</span><div>请对每个有效投标独立给出 0–100 整数分。提交后本轮不可修改，其他评分专家看不到你的原始分值。</div></div>
                <div class="table-wrap"><table class="results-table">
                    <thead><tr><th>有效投标人</th><th>报价</th><th>我的评分（0–100）</th></tr></thead>
                    <tbody>${rows}</tbody></table></div>
                <button class="btn btn-primary btn-sm" type="submit">提交第 ${view.roundNo} 轮独立评分</button>
            </form>`;
        }
        if ((view.myScores || []).length) {
            content += `<p class="panel-note">我的已提交评分：${view.myScores.map((s) => {
                const bid = (view.validBids || []).find((b) => b.bidId === s.bidId);
                return `${esc(bid ? bid.supplierName : "投标 #" + s.bidId)} ${s.score} 分`;
            }).join(" · ")}</p>`;
        }
        if (view.myAssignmentRole === "REVIEWER" && view.reviewStatus === "READY") {
            content += `<div class="case-actions">
                <button class="btn btn-primary btn-sm" type="button" data-action="confirm-expert">复核确认并产生评审结果</button>
                <button class="btn btn-outline btn-sm" type="button" data-action="return-expert">退回重评</button>
            </div>`;
        }
        if (view.allScores && view.allScores.length) {
            const scoreRows = view.allScores.map((s) => {
                const bid = (view.validBids || []).find((b) => b.bidId === s.bidId);
                return `<tr><td>${esc(s.expertUsername)}</td><td>${esc(bid ? bid.supplierName : "投标 #" + s.bidId)}</td><td>${s.score}</td></tr>`;
            }).join("");
            content += `<details class="announcement-box" ${view.reviewStatus === "READY" ? "open" : ""}>
                <summary><strong>全部专家评分（复核/监管可见）</strong></summary>
                <div class="table-wrap"><table class="results-table">
                    <thead><tr><th>专家</th><th>投标人</th><th>评分</th></tr></thead><tbody>${scoreRows}</tbody></table></div>
            </details>`;
        }
        if (view.myAssignmentRole === "SCORER") {
            content += `<p class="muted small">评分专家始终只能看到本人分值；复核人确认后投标结果会以正式评审结果和公告展示。</p>`;
        }
        return `<section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">EXPERT REVIEW</p><h2>专家独立评分与复核</h2></div></div>
            <div class="panel-body">${content}</div>
        </section>`;
    }

    function renderArchivePanel(detail) {
        if (!detail.archive) return "";
        return `<section class="panel"><div class="panel-head"><div><p class="panel-kicker">IMMUTABLE ARCHIVE</p><h2>归档快照</h2></div></div>
            <div class="panel-body"><div class="archive-box">
                <h3>标段已归档，交易主数据不可再修改</h3>
                <p>快照为归档时点版本，包含项目、标段、开标/评审/公告/异议/专家/担保订单与归档时的审计链位置。归档后担保结算回调仍可更新担保与订单并追加审计，但不会改动交易主数据。管理员可以基于快照 JSON 重算摘要进行核对。</p>
                <div class="hash-box"><label>快照 SHA-256</label><code>${esc(detail.archive.snapshotSha256)}</code></div>
                <div class="hash-box"><label>归档前审计链头哈希</label><code>${esc(detail.archive.auditHeadHash)}</code></div>
                <p style="margin-top:9px">归档时间：${formatDateTime(detail.archive.createdAt)}</p>
            </div></div></section>`;
    }

    function receiptHtml(myBid) {
        if (!myBid) return "";
        const status = BID_STATUS_LABELS[myBid.status] || myBid.status;
        const attachment = state.context && state.context.attachments && state.context.attachments.myBidAttachment;
        const attachmentHtml = attachment
            ? `<div class="receipt-meta">随版本密封的投标文件：${esc(attachment.originalName)}（${formatFileSize(attachment.sizeBytes)}）</div>`
            : "";
        return `<div class="receipt-top"><strong>投标版本 v${myBid.currentVersion}</strong><span class="status-badge status-${myBid.status === "VALID" ? "awarded" : myBid.status === "INVALID" ? "failed" : "evaluated"}">${esc(status)}</span></div>
            <div class="receipt-meta">密封提交时间：${formatDateTime(myBid.submittedAt)}</div>
            <span class="hash" title="${esc(myBid.ciphertextSha256)}">密文 SHA-256：${esc(myBid.ciphertextSha256)}</span>${attachmentHtml}`;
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
        const requiredBond = lot.bidBondCents || 0;
        const activeBond = (state.context.bonds || []).some((bond) =>
            bond.supplierOrgId === state.me.orgId && bond.status === "ACTIVE");
        const bondMissing = requiredBond > 0 && !activeBond;
        const buttonLabel = bondMissing ? "请先完成投标担保"
            : (hasBid ? "加密并重新提交（新版本）" : "加密并提交密封投标");
        const receipt = hasBid
            ? `<div class="receipt-box">${receiptHtml(myBid)}
                ${myBid.status === "WITHDRAWN" ? `<div class="receipt-meta" style="margin-top:5px">已撤回。你可以在截止前重新加密提交，系统会生成新的版本；旧版本永久保留但不参与开标。</div>` : ""}
                ${canWithdraw ? `<div style="margin-top:11px"><button class="btn btn-danger btn-sm" type="button" data-action="withdraw-bid">撤回到此版本（截止前）</button></div>` : ""}
              </div>`
            : `<div class="receipt-box empty">还没有密封投标。填写报价后，报价将在浏览器内加密，服务器只收到密文。</div>`;
        return `<section class="panel">
            <div class="panel-head"><div><p class="panel-kicker">SEALED BIDDING · 截止 ${formatDateTime(lot.bidDeadline)}</p><h2>${hasBid ? "修改或重新密封投标" : "提交密封投标"}</h2></div></div>
            <div class="panel-body">
                <div class="secure-note"><span class="lock">▣</span><div>你的报价、交付天数和备注会在本浏览器内用随机 AES-256 密钥加密，再用开标公钥包装密钥。提交接口不接收明文报价；开标前页面只显示回执与密文哈希。投标文件会先在浏览器内加密，再直传本地 MinIO。</div></div>
                ${bondMissing ? `<div class="notice notice-error">本标段要求 ¥ ${formatYuan(requiredBond)} 的投标担保，等待担保生效后才能提交新版本。</div>` : ""}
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
                    <label class="field field-full"><span>投标文件（可选，单个 ≤100MB）</span>
                        <input id="bid-file" type="file" accept=".pdf,.docx,.xlsx,.zip,.png,.jpg,.jpeg">
                        <small>可选，最大 100MB；提交前在本浏览器加密。每次提交新版本只能绑定一个新上传的投标文件。</small>
                    </label>
                    <div class="bid-actions">
                        <button class="btn btn-primary" type="submit" id="bid-submit" ${bondMissing ? "disabled" : ""}>${buttonLabel}</button>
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

    // ------------------------------------------------------------ 操作
    async function applyDetail(detail) {
        const reqSeq = ++state.detailRequestSeq;
        state.refreshing = false;
        state.detail = detail;
        state.lotId = detail.lot.id;
        state.lastUpdated = new Date();
        await loadAuditForDetail(reqSeq);
        await loadDetailContext(state.lotId, reqSeq, detail);
        if (reqSeq === state.detailRequestSeq) renderDetail();
    }

    async function handleAction(action, button) {
        if (action === "download-attachment") {
            if (button) button.disabled = true;
            try {
                await downloadAttachment(Number(button.dataset.attachmentId));
                toast("附件已保存。", "success");
            } catch (e) {
                toast("附件下载失败：" + e.message, "error");
            } finally {
                if (button) button.disabled = false;
            }
            return;
        }
        if (action === "delete-tender-attachment") {
            const attachmentId = Number(button.dataset.attachmentId);
            if (!window.confirm("确认删除该招标文件？草稿期删除后不可恢复。")) return;
            if (button) button.disabled = true;
            try {
                await api(`/api/attachments/${attachmentId}`, { method: "DELETE" });
                await refreshDetail(false);
                toast("招标文件已删除。", "success");
            } catch (e) {
                if (button) button.disabled = false;
                toast(e.message, "error");
                await refreshDetail(false);
            }
            return;
        }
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
        if (action === "terminate-lot") {
            const reason = window.prompt("请输入终止采购原因（将进入流标并立即生成担保退还/解除订单）：");
            if (reason === null) return;
            if (!reason.trim()) { toast("终止原因不能为空", "error"); return; }
            if (!window.confirm("确认终止采购？该操作不可撤销，之后只能归档。")) return;
            if (button) button.disabled = true;
            try {
                const detail = await api(`/api/lots/${state.lotId}/terminate`, {
                    method: "POST", body: { reason: reason.trim() }
                });
                await applyDetail(detail);
                toast("已终止采购并进入流标，已为有效担保创建退还/解除订单。", "success");
            } catch (e) {
                if (button) button.disabled = false;
                toast(e.message, "error");
                await refreshDetail(false);
            }
            return;
        }
        if (action === "forfeit-bond") {
            const bondId = Number(button.dataset.bondId);
            if (!window.confirm("确认没收/索赔中标供应商的担保？将生成待通道回调的没收订单。")) return;
            if (button) button.disabled = true;
            try {
                await api(`/api/lots/${state.lotId}/bonds/${bondId}/forfeit`, { method: "POST" });
                await refreshDetail(false);
                toast("已创建担保没收订单，等待渠道回调。", "success");
            } catch (e) {
                if (button) button.disabled = false;
                toast(e.message, "error");
                await refreshDetail(false);
            }
            return;
        }
        if (action === "simulate-bond-success") {
            const orderNo = button.dataset.orderNo;
            if (!orderNo) return;
            if (!window.confirm("确认模拟渠道成功回调？这会把待生效担保直接置为已生效。")) return;
            if (button) button.disabled = true;
            try {
                const result = await api(`/api/finance/orders/${encodeURIComponent(orderNo)}/simulate-success`, {
                    method: "POST"
                });
                await refreshDetail(false);
                if (result && result.applied) {
                    toast("模拟渠道成功回调已生效，担保已激活。", "success");
                } else {
                    toast(result && result.message ? `模拟渠道成功回调已处理：${result.message}` : "模拟渠道成功回调已处理。", "success");
                }
            } catch (e) {
                if (button) button.disabled = false;
                toast(e.message, "error");
                await refreshDetail(false);
            }
            return;
        }
        if (action === "decide-case") {
            const caseId = Number(button.dataset.caseId);
            const decision = button.dataset.decision;
            const note = window.prompt(decision === "UPHELD"
                ? "请输入认定成立的处理意见："
                : "请输入驳回/不成立的处理意见：");
            if (note === null) return;
            if (!note.trim()) { toast("处理意见不能为空", "error"); return; }
            if (button) button.disabled = true;
            try {
                await api(`/api/objections/${caseId}/decision`, {
                    method: "POST", body: { decision, note: note.trim() }
                });
                await refreshDetail(false);
                toast(decision === "UPHELD" ? "已认定成立，继续阻断定标。" : "已驳回，阻断案件数量已更新。", "success");
            } catch (e) {
                if (button) button.disabled = false;
                toast(e.message, "error");
                await refreshDetail(false);
            }
            return;
        }
        if (action === "confirm-expert") {
            const view = state.context.expertReview;
            if (!view) return;
            if (!window.confirm(`确认第 ${view.roundNo} 轮专家评审结果？确认后将生成评审排名并进入公示。`)) return;
            if (button) button.disabled = true;
            try {
                await api(`/api/lots/${state.lotId}/expert-review/confirm`, {
                    method: "POST", body: { roundNo: view.roundNo }
                });
                await refreshDetail(false);
                toast("专家评审已复核确认，评审结果与排名已生成。", "success");
            } catch (e) {
                if (button) button.disabled = false;
                toast(e.message, "error");
                await refreshDetail(false);
            }
            return;
        }
        if (action === "return-expert") {
            const view = state.context.expertReview;
            if (!view) return;
            const reason = window.prompt("请输入退回重评原因（将开启下一轮独立评分）：");
            if (reason === null) return;
            if (!reason.trim()) { toast("退回原因不能为空", "error"); return; }
            if (button) button.disabled = true;
            try {
                await api(`/api/lots/${state.lotId}/expert-review/${view.roundNo}/return`, {
                    method: "POST", body: { reason: reason.trim() }
                });
                await refreshDetail(false);
                toast("已退回，下一轮独立评分开始。", "success");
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

    // ------------------------------------------------------------ 密封投标（WebCrypto）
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

    function guessedAttachmentContentType(file) {
        if (file.type) return file.type;
        const name = String(file.name || "").toLowerCase();
        const extension = name.includes(".") ? name.slice(name.lastIndexOf(".") + 1) : "";
        const types = {
            pdf: "application/pdf",
            docx: "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            xlsx: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
            zip: "application/zip",
            png: "image/png",
            jpg: "image/jpeg",
            jpeg: "image/jpeg"
        };
        return types[extension] || "application/octet-stream";
    }

    async function encryptBidFile(file) {
        if (!window.crypto || !window.crypto.subtle) {
            throw new Error("当前浏览器不支持 WebCrypto；请使用 Chrome/Edge 并通过 localhost 或 HTTPS 访问");
        }
        const plaintext = await file.arrayBuffer();
        const sha256 = await sha256Hex(plaintext);
        const key = await window.crypto.subtle.generateKey(
            { name: "AES-GCM", length: 256 }, true, ["encrypt"]
        );
        const iv = window.crypto.getRandomValues(new Uint8Array(12));
        const ciphertext = await window.crypto.subtle.encrypt({ name: "AES-GCM", iv }, key, plaintext);
        const rawKey = await window.crypto.subtle.exportKey("raw", key);
        return {
            ciphertext,
            key: arrayBufferToBase64(rawKey),
            iv: arrayBufferToBase64(iv),
            sha256
        };
    }

    async function postPresignedUpload(created, body, fileName) {
        const fields = created.uploadFields || {};
        const contentType = fields["Content-Type"] || "application/octet-stream";
        const form = new FormData();
        for (const [key, value] of Object.entries(fields)) {
            form.append(key, value);
        }
        const part = body instanceof Blob && body.type === contentType
            ? body : new Blob([body], { type: contentType });
        form.append("file", part, fileName);
        return fetch(created.uploadUrl, { method: "POST", body: form });
    }

    async function uploadBidAttachment(file) {
        if (file.size > 100 * 1024 * 1024) throw new Error("单个投标文件不能超过 100MB");
        const encrypted = await encryptBidFile(file);
        const created = await api(`/api/lots/${state.lotId}/attachments`, {
            method: "POST",
            body: {
                kind: "BID",
                fileName: file.name,
                contentType: guessedAttachmentContentType(file),
                sizeBytes: file.size,
                sha256: encrypted.sha256
            }
        });
        const response = await postPresignedUpload(created, encrypted.ciphertext, file.name);
        if (!response.ok) throw new Error("上传投标文件密文失败（HTTP " + response.status + "）");
        await api(`/api/attachments/${created.id}/complete`, { method: "POST" });
        return { id: created.id, key: encrypted.key, iv: encrypted.iv };
    }

    async function submitTenderUploadForm(form) {
        const input = form.querySelector("#tender-file");
        const file = input && input.files && input.files[0];
        if (!file) {
            toast("请选择要上传的招标文件。", "error");
            return;
        }
        const submit = form.querySelector("button[type=submit]");
        if (submit) {
            submit.disabled = true;
            submit.textContent = "正在上传招标文件…";
        }
        let createdId = null;
        let completed = false;
        try {
            if (file.size > 100 * 1024 * 1024) throw new Error("单个招标文件不能超过 100MB");
            const buffer = await file.arrayBuffer();
            const sha256 = await sha256Hex(buffer);
            const created = await api(`/api/lots/${state.lotId}/attachments`, {
                method: "POST",
                body: {
                    kind: "TENDER",
                    fileName: file.name,
                    contentType: guessedAttachmentContentType(file),
                    sizeBytes: file.size,
                    sha256
                }
            });
            createdId = created.id;
            const response = await postPresignedUpload(created, file, file.name);
            if (!response.ok) throw new Error("上传招标文件失败（HTTP " + response.status + "）");
            await api(`/api/attachments/${created.id}/complete`, { method: "POST" });
            completed = true;
            await refreshDetail(false);
            toast("招标文件已上传；发布前可删除或继续添加。", "success");
        } catch (e) {
            if (createdId !== null && !completed) {
                try {
                    await api(`/api/attachments/${createdId}`, { method: "DELETE" });
                } catch (cleanupError) {
                    // 取消失败时，PENDING 附件仍会出现在草稿期列表中，采购人可以手动取消。
                }
            }
            if (createdId !== null) await refreshDetail(false);
            toast("招标文件上传失败：" + e.message, "error");
            if (submit) {
                submit.disabled = false;
                submit.textContent = "上传招标文件";
            }
        }
    }

    async function downloadAttachment(attachmentId) {
        const info = await api(`/api/attachments/${attachmentId}/download`);
        const response = await fetch(info.url);
        if (!response.ok) throw new Error("从对象存储获取附件失败（HTTP " + response.status + "）");
        let bytes = await response.arrayBuffer();
        const expectedSha = String(info.sha256 || "").toLowerCase();
        if (info.encrypted) {
            if (!window.crypto || !window.crypto.subtle) {
                throw new Error("当前浏览器不支持 WebCrypto，无法解密投标文件");
            }
            if (!info.fileKey || !info.iv) throw new Error("下载凭证缺少解密参数");
            let plaintext;
            try {
                const key = await window.crypto.subtle.importKey(
                    "raw", base64ToBytes(info.fileKey).buffer, { name: "AES-GCM" }, false, ["decrypt"]
                );
                plaintext = await window.crypto.subtle.decrypt(
                    { name: "AES-GCM", iv: base64ToBytes(info.iv) }, key, bytes
                );
            } catch (e) {
                throw new Error("投标文件解密失败，可能已被篡改或密钥不匹配");
            }
            bytes = plaintext;
        }
        if (expectedSha && await sha256Hex(bytes) !== expectedSha) {
            throw new Error("摘要校验失败，已拒绝保存文件");
        }
        const blob = new Blob([bytes], { type: info.contentType || "application/octet-stream" });
        const objectUrl = URL.createObjectURL(blob);
        const link = document.createElement("a");
        link.href = objectUrl;
        link.download = info.fileName || "附件";
        document.body.appendChild(link);
        link.click();
        link.remove();
        window.setTimeout(() => URL.revokeObjectURL(objectUrl), 1000);
    }

    async function submitBidForm(form) {
        if (state.submitting) return;
        const lotId = state.lotId;
        const currentLot = state.detail && state.detail.lot;
        if (currentLot && (currentLot.bidBondCents || 0) > 0) {
            const activeBond = (state.context.bonds || []).some((bond) =>
                bond.supplierOrgId === state.me.orgId && bond.status === "ACTIVE");
            if (!activeBond) {
                toast("请先完成并等待投标担保生效，再提交新的密封投标。", "error");
                return;
            }
        }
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
        const basePayload = { priceCents };
        if (daysRaw !== "") basePayload.deliveryDays = Number(daysRaw);
        basePayload.remark = remark;
        const basePayloadJson = JSON.stringify(basePayload);
        const fileInput = form.querySelector("#bid-file");
        const file = fileInput && fileInput.files && fileInput.files[0] ? fileInput.files[0] : null;
        const fileSignature = file ? `${file.name}\u0000${file.size}\u0000${file.lastModified}` : "none";
        const button = $("#bid-submit");
        state.submitting = true;
        if (button) { button.disabled = true; button.textContent = "正在准备投标…"; }
        try {
            // 网络出错后重试同一份尚未成功提交的报价/附件时，复用同一个附件、密钥、信封和幂等键。
            if (!state.pendingSubmission || state.pendingSubmission.lotId !== lotId
                || state.pendingSubmission.basePayloadJson !== basePayloadJson
                || state.pendingSubmission.fileSignature !== fileSignature) {
                state.pendingSubmission = {
                    lotId,
                    basePayloadJson,
                    fileSignature,
                    idempotencyKey: window.crypto.randomUUID(),
                    attachment: null,
                    envelope: null
                };
            }
            const pending = state.pendingSubmission;
            if (!pending.envelope) {
                const payload = Object.assign({}, basePayload);
                if (file) {
                    if (!pending.attachment) {
                        if (button) button.textContent = "正在浏览器内加密并上传投标文件…";
                        pending.attachment = await uploadBidAttachment(file);
                    }
                    payload.attachment = {
                        id: pending.attachment.id,
                        key: pending.attachment.key,
                        iv: pending.attachment.iv
                    };
                }
                if (button) button.textContent = "正在浏览器内加密密封信封…";
                pending.envelope = await buildSealedEnvelope(payload);
            }
            if (button) button.textContent = "正在提交密封信封…";
            const requestBody = Object.assign({}, pending.envelope);
            if (pending.attachment) requestBody.attachmentId = pending.attachment.id;
            const receipt = await api(`/api/lots/${lotId}/bids`, {
                method: "POST",
                headers: { "Idempotency-Key": pending.idempotencyKey },
                body: requestBody
            });
            toast(`密封投标已提交：版本 v${receipt.versionNo}，回执哈希 ${shortHash(receipt.ciphertextSha256)}`, "success");
            const detail = await api(`/api/lots/${lotId}`);
            await applyDetail(detail);
            // 在 POST 确认成功且最新详情渲染完成之前，保留待提交的信封和密钥。
            // 如果随后的 GET 发生网络故障，下次点击会复用同一个幂等键和信封，不会创建 v+1。
            state.pendingSubmission = null;
        } catch (e) {
            if (!e.network) {
                // 服务端明确拒绝意味着本次待处理的幂等尝试已经结束。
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

    async function submitBondForm(event) {
        event.preventDefault();
        const lotId = state.lotId;
        const bondType = $("#bond-type").value;
        let validUntil = null;
        if (bondType === "GUARANTEE") {
            const raw = $("#bond-valid-until").value;
            if (!raw) {
                toast("银行保函必须填写晚于投标截止时间的有效期。", "error");
                return;
            }
            try {
                validUntil = localInputToInstant(raw);
            } catch (e) {
                toast(e.message, "error");
                return;
            }
        }
        const body = { bondType };
        if (validUntil) body.validUntil = validUntil;
        const submit = event.target.querySelector("button[type=submit]");
        if (submit) submit.disabled = true;
        let created;
        try {
            created = await api(`/api/lots/${lotId}/bonds`, { method: "POST", body });
        } catch (e) {
            toast(e.message, "error");
            if (submit) submit.disabled = false;
            return;
        }
        const pendingOrder = (created.orders || []).find((order) =>
            order.purpose === "ACTIVATE" && order.status === "PENDING");
        try {
            if (!pendingOrder) {
                await refreshDetail(false);
                toast("担保申请已创建，但未找到待处理的激活订单，请刷新查看。", "error");
                return;
            }
            await api(`/api/finance/orders/${encodeURIComponent(pendingOrder.orderNo)}/simulate-success`, {
                method: "POST"
            });
            await refreshDetail(false);
            const mine = (state.context.bonds || []).find((bond) => bond.supplierOrgId === state.me.orgId);
            if (mine && mine.status === "ACTIVE") {
                toast("担保已生效，可以提交密封投标。", "success");
            } else {
                toast("担保申请已创建，但模拟渠道成功回调未使担保生效。", "error");
            }
        } catch (e) {
            toast("担保申请已创建，但模拟渠道成功回调失败：" + e.message, "error");
            await refreshDetail(false);
        } finally {
            if (submit) submit.disabled = false;
        }
    }

    async function submitObjectionForm(event) {
        event.preventDefault();
        const caseType = $("#objection-type").value;
        const title = $("#objection-title").value.trim();
        const content = $("#objection-content").value.trim();
        if (title.length < 2 || title.length > 200) {
            toast("标题需要 2 到 200 个字符。", "error");
            return;
        }
        if (content.length < 5 || content.length > 2000) {
            toast("具体内容需要 5 到 2000 个字符。", "error");
            return;
        }
        const submit = event.target.querySelector("button[type=submit]");
        if (submit) submit.disabled = true;
        try {
            await api(`/api/lots/${state.lotId}/objections`, {
                method: "POST", body: { caseType, title, content }
            });
            await refreshDetail(false);
            toast(caseType === "COMPLAINT" ? "投诉已提交监管，未决期间阻断定标。" : "异议已提交采购人，未决期间阻断定标。", "success");
        } catch (e) {
            toast(e.message, "error");
            if (submit) submit.disabled = false;
        }
    }

    async function submitExpertScoreForm(event) {
        event.preventDefault();
        const form = event.target;
        const roundNo = Number(form.dataset.roundNo);
        const inputs = Array.from(form.querySelectorAll(".expert-score-input"));
        const scores = [];
        for (const input of inputs) {
            const raw = input.value.trim();
            if (!/^\d{1,3}$/.test(raw) || Number(raw) < 0 || Number(raw) > 100) {
                toast("每项评分必须是 0 到 100 的整数。", "error");
                return;
            }
            scores.push({ bidId: Number(input.dataset.bidId), score: Number(raw) });
        }
        if (!scores.length) {
            toast("没有可评分的有效投标。", "error");
            return;
        }
        const submit = form.querySelector("button[type=submit]");
        if (submit) submit.disabled = true;
        try {
            await api(`/api/lots/${state.lotId}/expert-scores`, {
                method: "POST", body: { roundNo, scores }
            });
            await refreshDetail(false);
            toast(`第 ${roundNo} 轮独立评分已提交，本轮不可修改。`, "success");
        } catch (e) {
            toast(e.message, "error");
            if (submit) submit.disabled = false;
        }
    }

    // ------------------------------------------------------------ 草稿弹窗
    async function ensureExpertUsers() {
        if (state.expertUsers) return state.expertUsers;
        try {
            state.expertUsers = await api("/api/expert-users");
        } catch (e) {
            state.expertUsers = [];
            toast(`加载专家库失败：${e.message}`, "error");
        }
        return state.expertUsers;
    }

    function renderDraftExpertPanel(selectedScorers, selectedReviewer) {
        const experts = state.expertUsers || [];
        const selectedIds = (selectedScorers || []).map(Number);
        $("#draft-scorers").innerHTML = experts.map((expert) => `<label class="expert-check">
            <input type="checkbox" class="draft-scorer" value="${expert.id}" ${selectedIds.includes(Number(expert.id)) ? "checked" : ""}>
            <span>${esc(expert.displayName)}<small>${esc(expert.username)}</small></span>
        </label>`).join("");
        $("#draft-reviewer").innerHTML = `<option value="">请选择复核专家</option>`
            + experts.map((expert) => `<option value="${expert.id}" ${Number(selectedReviewer) === Number(expert.id) ? "selected" : ""}>${esc(expert.displayName)} · ${esc(expert.username)}</option>`).join("");
    }

    function syncDraftExpertPanelVisibility() {
        $("#draft-expert-panel").hidden = $("#draft-evaluation-rule").value !== "EXPERT_SCORE_V1";
    }

    async function openDraftModal(lotId) {
        const editing = !!lotId;
        $("#draft-form").reset();
        $("#draft-lot-id").value = lotId || "";
        $("#draft-title").textContent = editing ? "编辑采购项目草稿" : "新建采购项目";
        $("#draft-save").textContent = editing ? "保存草稿修改" : "保存草稿";
        let selectedScorers = [];
        let selectedReviewer = null;
        if (editing && state.detail) {
            const { lot, project } = state.detail;
            $("#draft-name").value = lot.name;
            $("#draft-description").value = project.description || "";
            $("#draft-max-price").value = formatYuan(lot.maxPriceCents).replace(/,/g, "");
            $("#draft-deadline").value = toDateTimeLocalValue(lot.bidDeadline);
            $("#draft-publicity").value = lot.publicitySeconds;
            $("#draft-evaluation-rule").value = lot.evaluationRule || "LOWEST_PRICE_V1";
            $("#draft-bond").value = (lot.bidBondCents || 0) > 0
                ? formatYuan(lot.bidBondCents).replace(/,/g, "") : "";
            selectedScorers = lot.expertScorerIds || [];
            selectedReviewer = lot.expertReviewerUserId || null;
        } else {
            const next = new Date(Date.now() + 10 * 60 * 1000);
            next.setSeconds(0, 0);
            $("#draft-deadline").value = toDateTimeLocalValue(next);
            $("#draft-publicity").value = 60;
            $("#draft-evaluation-rule").value = "LOWEST_PRICE_V1";
            $("#draft-bond").value = "";
        }
        if (state.me.role === "PURCHASER") {
            await ensureExpertUsers();
            if (!editing && !selectedScorers.length && state.expertUsers.length) {
                const defaults = state.expertUsers.filter((expert) => /^expert\d+$/.test(expert.username))
                    .slice(0, 3).map((expert) => expert.id);
                if (defaults.length === 3) selectedScorers = defaults;
                const reviewer = state.expertUsers.find((expert) => expert.username === "expert_reviewer");
                if (reviewer) selectedReviewer = reviewer.id;
            }
            renderDraftExpertPanel(selectedScorers, selectedReviewer);
            syncDraftExpertPanelVisibility();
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
        let evaluationRule;
        let bidBondCents;
        try {
            maxPriceCents = parseYuanToCents($("#draft-max-price").value);
            bidDeadline = localInputToInstant($("#draft-deadline").value);
            const raw = $("#draft-publicity").value.trim();
            if (!/^\d+$/.test(raw)) throw new Error("公示期必须是整数秒");
            publicitySeconds = Number(raw);
            if (publicitySeconds < 1 || publicitySeconds > 31536000) throw new Error("公示期必须在 1 秒到 365 天之间");
            evaluationRule = $("#draft-evaluation-rule").value || "LOWEST_PRICE_V1";
            const bondRaw = $("#draft-bond").value.trim();
            bidBondCents = 0;
            if (bondRaw !== "") {
                bidBondCents = /^0+(\.0{1,2})?$/.test(bondRaw) ? 0 : parseYuanToCents(bondRaw);
            }
        } catch (e) {
            toast(e.message, "error");
            return;
        }
        const body = {
            name: $("#draft-name").value.trim(),
            description: $("#draft-description").value,
            maxPriceCents,
            bidDeadline,
            publicitySeconds,
            evaluationRule,
            bidBondCents
        };
        const saveButton = $("#draft-save");
        saveButton.disabled = true;
        try {
            const detail = editingId
                ? await api(`/api/lots/${editingId}`, { method: "PUT", body })
                : await api("/api/lots", { method: "POST", body });
            let latestDetail = detail;
            let panelWarning = null;
            if (evaluationRule === "EXPERT_SCORE_V1") {
                const scorerIds = Array.from(document.querySelectorAll(".draft-scorer:checked"))
                    .map((input) => Number(input.value));
                const reviewerRaw = $("#draft-reviewer").value;
                const reviewerId = reviewerRaw ? Number(reviewerRaw) : null;
                if (scorerIds.length === 3 && reviewerId) {
                    try {
                        await api(`/api/lots/${detail.lot.id}/expert-panel`, {
                            method: "PUT", body: { scorerUserIds: scorerIds, reviewerUserId: reviewerId }
                        });
                        latestDetail = await api(`/api/lots/${detail.lot.id}`);
                    } catch (panelError) {
                        panelWarning = panelError.message;
                    }
                } else {
                    panelWarning = "请选择 3 名评分专家和 1 名与评分人不同的复核专家";
                }
            }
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
            await applyDetail(latestDetail);
            if (panelWarning) {
                toast(`草稿已保存，但专家面板未配置：${panelWarning}`, "error");
            } else {
                toast(editingId ? "草稿已保存。" : "草稿已创建。确认信息后点击“发布招标”。", "success");
            }
        } catch (e) {
            toast(e.message, "error");
        } finally {
            saveButton.disabled = false;
        }
    }

    // ------------------------------------------------------------ 轮询与退出登录
    function startPolling() {
        window.setInterval(() => {
            if (document.hidden || state.view !== "detail" || !state.detail || state.refreshing || state.submitting || state.modalOpen) return;
            const active = document.activeElement;
            if (active && active.closest && active.closest("#detail-content input, #detail-content textarea, #detail-content select")) return;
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

    // ------------------------------------------------------------ 事件绑定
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
            if (!event.target) return;
            if (event.target.id === "bid-form") {
                event.preventDefault();
                submitBidForm(event.target);
            } else if (event.target.id === "tender-upload-form") {
                event.preventDefault();
                submitTenderUploadForm(event.target);
            } else if (event.target.id === "bond-form") {
                submitBondForm(event);
            } else if (event.target.id === "objection-form") {
                submitObjectionForm(event);
            } else if (event.target.id === "expert-score-form") {
                submitExpertScoreForm(event);
            }
        });

        $("#draft-form").addEventListener("submit", saveDraftFromForm);
        $("#draft-evaluation-rule").addEventListener("change", syncDraftExpertPanelVisibility);
        $("#supervision-filter-form").addEventListener("submit", async (event) => {
            event.preventDefault();
            const s = state.supervision;
            try {
                s.filters = {
                    status: $("#sup-status").value,
                    keyword: $("#sup-keyword").value.trim(),
                    from: $("#sup-from").value ? localInputToInstant($("#sup-from").value) : "",
                    to: $("#sup-to").value ? localInputToInstant($("#sup-to").value) : ""
                };
            } catch (e) {
                toast(e.message, "error");
                return;
            }
            s.page = 0;
            await loadLots();
        });
        $("#sup-reset").addEventListener("click", async () => {
            $("#supervision-filter-form").reset();
            state.supervision.filters = { status: "", keyword: "", from: "", to: "" };
            state.supervision.page = 0;
            await loadLots();
        });
        $("#export-lots-btn").addEventListener("click", async () => {
            try {
                await downloadCsv("/api/supervision/lots/export.csv?" + supervisionQuery(), "supervision-lots.csv");
                toast("标段台账 CSV 已导出。", "success");
            } catch (e) {
                toast(e.message, "error");
            }
        });
        $("#export-audit-btn").addEventListener("click", async () => {
            try {
                await downloadCsv("/api/supervision/audit/export.csv", "supervision-audit.csv");
                toast("审计日志 CSV 已导出。", "success");
            } catch (e) {
                toast(e.message, "error");
            }
        });
        $("#sup-prev").addEventListener("click", async () => {
            if (state.supervision.page <= 0) return;
            state.supervision.page--;
            await loadLots();
        });
        $("#sup-next").addEventListener("click", async () => {
            const s = state.supervision;
            if ((s.page + 1) * s.size >= s.total) return;
            s.page++;
            await loadLots();
        });
        $("#recon-submit").addEventListener("click", submitReconciliation);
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
