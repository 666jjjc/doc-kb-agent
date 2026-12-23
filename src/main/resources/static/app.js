const state = {
    sessionId: localStorage.getItem("dockb.sessionId") || "",
    demoMode: true
};

const els = {
    modeBadge: document.getElementById("modeBadge"),
    uploadForm: document.getElementById("uploadForm"),
    fileInput: document.getElementById("fileInput"),
    uploadError: document.getElementById("uploadError"),
    documentList: document.getElementById("documentList"),
    messages: document.getElementById("messages"),
    chatForm: document.getElementById("chatForm"),
    questionInput: document.getElementById("questionInput"),
    chatError: document.getElementById("chatError")
};

async function api(path, options) {
    const response = await fetch(path, options);
    const text = await response.text();
    const data = text ? JSON.parse(text) : {};
    if (!response.ok) {
        throw new Error(data.error || "请求失败");
    }
    return data;
}

function showError(el, message) {
    el.hidden = !message;
    el.textContent = message || "";
}

function setMode(demoMode) {
    state.demoMode = demoMode;
    els.modeBadge.textContent = demoMode ? "演示模式" : "模型模式";
    els.modeBadge.classList.toggle("live", !demoMode);
}

async function loadStatus() {
    const status = await api("/api/status");
    setMode(status.demoMode);
}

async function loadDocuments() {
    const documents = await api("/api/documents");
    els.documentList.innerHTML = "";
    documents.forEach((doc) => {
        const item = document.createElement("li");
        const meta = document.createElement("div");
        meta.className = "doc-meta";
        const name = document.createElement("div");
        name.className = "doc-name";
        name.textContent = doc.filename;
        const sub = document.createElement("div");
        sub.className = "doc-sub";
        sub.textContent = doc.chunkCount + " 块";
        meta.appendChild(name);
        meta.appendChild(sub);
        const remove = document.createElement("button");
        remove.className = "link-btn";
        remove.type = "button";
        remove.textContent = "删除";
        remove.addEventListener("click", async () => {
            await api("/api/documents/" + doc.id, { method: "DELETE" });
            await loadDocuments();
        });
        item.appendChild(meta);
        item.appendChild(remove);
        els.documentList.appendChild(item);
    });
}

async function ensureSession() {
    if (state.sessionId) {
        try {
            const session = await api("/api/sessions/" + state.sessionId);
            renderHistory(session.messages || []);
            return;
        } catch (err) {
            state.sessionId = "";
        }
    }
    const session = await api("/api/sessions", { method: "POST" });
    state.sessionId = session.id;
    localStorage.setItem("dockb.sessionId", state.sessionId);
    els.messages.innerHTML = "";
}

function renderHistory(messages) {
    els.messages.innerHTML = "";
    messages.forEach((message) => {
        appendMessage(message.role, message.content, message.citations || [], message.toolTraces || [], message.demoMode);
    });
}

function appendMessage(role, content, citations, traces, demoMode) {
    const wrap = document.createElement("div");
    wrap.className = "bubble " + role;
    const text = document.createElement("div");
    text.textContent = content;
    wrap.appendChild(text);

    if (role === "assistant") {
        if (demoMode) {
            const mode = document.createElement("div");
            mode.className = "doc-sub";
            mode.textContent = "演示模式";
            wrap.appendChild(mode);
        }
        if (citations && citations.length) {
            const box = document.createElement("div");
            box.className = "citations";
            citations.forEach((citation) => {
                const card = document.createElement("div");
                card.className = "citation";
                const title = document.createElement("strong");
                title.textContent = citation.documentName + " · " + citation.location;
                const snippet = document.createElement("div");
                snippet.textContent = citation.snippet;
                card.appendChild(title);
                card.appendChild(snippet);
                box.appendChild(card);
            });
            wrap.appendChild(box);
        }
        if (traces && traces.length) {
            const box = document.createElement("div");
            box.className = "traces";
            traces.forEach((trace) => {
                const card = document.createElement("div");
                card.className = "trace";
                const title = document.createElement("strong");
                title.textContent = trace.stepIndex + ". " + trace.toolName
                    + " · " + (trace.success ? "成功" : "失败")
                    + " · " + trace.durationMs + " ms";
                const args = document.createElement("div");
                args.textContent = trace.argumentsJson || "";
                card.appendChild(title);
                card.appendChild(args);
                if (!trace.success && trace.errorMessage) {
                    const err = document.createElement("div");
                    err.textContent = trace.errorMessage;
                    card.appendChild(err);
                }
                box.appendChild(card);
            });
            wrap.appendChild(box);
        }
    }
    els.messages.appendChild(wrap);
    els.messages.scrollTop = els.messages.scrollHeight;
}

els.uploadForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    showError(els.uploadError, "");
    const file = els.fileInput.files[0];
    if (!file) {
        showError(els.uploadError, "请选择要上传的文件");
        return;
    }
    const body = new FormData();
    body.append("file", file);
    try {
        await api("/api/documents", { method: "POST", body });
        els.fileInput.value = "";
        await loadDocuments();
    } catch (err) {
        showError(els.uploadError, err.message);
    }
});

els.chatForm.addEventListener("submit", async (event) => {
    event.preventDefault();
    showError(els.chatError, "");
    const question = els.questionInput.value.trim();
    if (!question) {
        return;
    }
    appendMessage("user", question, [], [], false);
    els.questionInput.value = "";
    try {
        const result = await api("/api/sessions/" + state.sessionId + "/messages", {
            method: "POST",
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify({ content: question })
        });
        setMode(result.demoMode);
        appendMessage("assistant", result.answer, result.citations, result.toolTraces, result.demoMode);
    } catch (err) {
        showError(els.chatError, err.message);
    }
});

(async function init() {
    await loadStatus();
    await loadDocuments();
    await ensureSession();
})();
