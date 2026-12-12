import { createElementFromHtml, xmlEscape } from "../util";

/* global crumb, dialog */

const POLL_INTERVAL = 60 * 1000;

function init() {
  const button = document.getElementById("ch-system-messages-button");
  if (!button) {
    return;
  }

  const rootUrl = document.head.dataset.rooturl;
  const seenKey = `ch-system-messages-seen:${rootUrl}`;
  const dismissedKey = `ch-system-messages-dismissed:${rootUrl}`;
  const symbols = document.getElementById("ch-system-messages-symbols");
  const badge = button.querySelector(".ch-system-messages-badge");

  let state = { canDismissOnServer: false, messages: [] };

  function readSet(key) {
    try {
      const value = JSON.parse(localStorage.getItem(key));
      return new Set(Array.isArray(value) ? value : []);
    } catch {
      return new Set();
    }
  }

  function writeSet(key, set) {
    try {
      localStorage.setItem(key, JSON.stringify([...set]));
    } catch {
      // localStorage might be unavailable (e.g. privacy settings), ignore
    }
  }

  // remove uids of messages that no longer exist
  function prune(key, uids) {
    const set = readSet(key);
    const pruned = new Set([...set].filter((uid) => uids.has(uid)));
    if (pruned.size !== set.size) {
      writeSet(key, pruned);
    }
    return pruned;
  }

  function isDismissed(message) {
    if (!message.dismissible) {
      return false;
    }
    if (state.canDismissOnServer) {
      return message.dismissed;
    }
    return readSet(dismissedKey).has(message.uid);
  }

  function activeMessages() {
    return state.messages.filter((m) => !isDismissed(m));
  }

  function dismissedMessages() {
    return state.messages.filter((m) => isDismissed(m));
  }

  function severity(messages) {
    if (messages.some((m) => m.level === "danger")) {
      return "danger";
    }
    if (messages.some((m) => m.level === "warning")) {
      return "warning";
    }
    return "info";
  }

  function updateButton() {
    const active = activeMessages();
    button.classList.toggle("jenkins-hidden", active.length === 0);
    if (badge) {
      badge.classList.remove("jenkins-!-danger-color", "jenkins-!-warning-color", "jenkins-!-info-color");
      badge.classList.add(`jenkins-!-${severity(active)}-color`);
    }
  }

  function fetchMessages() {
    return fetch(`${rootUrl}/customizable-header/systemMessages`, { cache: "no-store" })
      .then((rsp) => (rsp.ok ? rsp.json() : Promise.reject(rsp.status)))
      .then((data) => {
        state = data;
        const uids = new Set(state.messages.map((m) => m.uid));
        prune(seenKey, uids);
        prune(dismissedKey, uids);
        updateButton();
        return state;
      });
  }

  function symbol(level) {
    const name = level === "success" ? "info" : level;
    const span = symbols?.content.querySelector(`[data-level="${name}"]`);
    return span ? span.innerHTML : "";
  }

  function dismiss(message) {
    if (state.canDismissOnServer) {
      message.dismissed = true;
      fetch(`${rootUrl}/customizable-header/dismissMessage?${new URLSearchParams({ uid: message.uid })}`, {
        method: "post",
        headers: crumb.wrap({}),
      });
    } else {
      const set = readSet(dismissedKey);
      set.add(message.uid);
      writeSet(dismissedKey, set);
    }
    updateButton();
  }

  function renderMessage(message, dismissed) {
    const entry = createElementFromHtml(`
      <div class="jenkins-alert jenkins-alert-${xmlEscape(message.level)} ch-system-message ${
        dismissed ? "ch-system-message--dismissed" : ""
      }">
        ${message.includeSymbol ? symbol(message.level) : ""}
        <div class="ch-system-message__text"></div>
      </div>`);
    // html has already been sanitized on the server by the configured markup formatter
    entry.querySelector(".ch-system-message__text").innerHTML = message.html;
    if (!dismissed && message.dismissible) {
      const dismissButton = createElementFromHtml(`
        <button type="button" class="jenkins-button jenkins-button--tertiary ch-dismiss-button"
                title="${xmlEscape(button.dataset.dismiss)}">
          ${symbol("dismiss")}
        </button>`);
      dismissButton.addEventListener("click", () => {
        dismiss(message);
        renderContent(entry.closest(".ch-system-messages"));
      });
      entry.appendChild(dismissButton);
    }
    return entry;
  }

  function renderContent(container) {
    const showDismissed = container.dataset.showDismissed === "true";
    container.innerHTML = "";

    const active = activeMessages();
    const dismissed = dismissedMessages();

    if (active.length === 0) {
      const empty = document.createElement("p");
      empty.className = "ch-system-messages__empty";
      empty.textContent = button.dataset.noMessages;
      container.appendChild(empty);
    }
    active.forEach((m) => container.appendChild(renderMessage(m, false)));

    if (dismissed.length > 0) {
      const toggle = document.createElement("button");
      toggle.type = "button";
      toggle.className = "jenkins-button jenkins-button--tertiary ch-system-messages__toggle";
      toggle.textContent = `${showDismissed ? button.dataset.hideDismissed : button.dataset.showDismissed} (${
        dismissed.length
      })`;
      toggle.addEventListener("click", () => {
        container.dataset.showDismissed = showDismissed ? "false" : "true";
        renderContent(container);
      });
      container.appendChild(toggle);

      if (showDismissed) {
        dismissed.forEach((m) => container.appendChild(renderMessage(m, true)));
      }
    }
  }

  function openDialog() {
    const container = document.createElement("div");
    container.className = "ch-system-messages";
    container.dataset.showDismissed = "false";
    renderContent(container);

    // everything that is shown now is considered as seen
    const seen = readSet(seenKey);
    activeMessages().forEach((m) => seen.add(m.uid));
    writeSet(seenKey, seen);

    dialog
      .modal(container, {
        title: button.dataset.title,
        maxWidth: "900px",
        minWidth: "600px",
      })
      .catch(() => {});
  }

  button.addEventListener("click", (e) => {
    e.preventDefault();
    fetchMessages()
      .catch(() => state)
      .then(openDialog);
  });

  fetchMessages()
    .then(() => {
      const seen = readSet(seenKey);
      if (activeMessages().some((m) => !seen.has(m.uid))) {
        openDialog();
      }
    })
    .catch(() => {});

  setInterval(() => {
    if (!document.hidden) {
      fetchMessages().catch(() => {});
    }
  }, POLL_INTERVAL);

  document.addEventListener("visibilitychange", () => {
    if (!document.hidden) {
      fetchMessages().catch(() => {});
    }
  });
}

export default { init };
