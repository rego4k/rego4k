// The Rocket web component <request-failure>: a message when the server does not answer an action of the page, or rejects
// it. Without it, a button with a failed request looks dead. The server writes the messages (see `requestFailure` in
// RequestFailures.kt), each as a hidden child with the name of its failure in `data-failure`. The component shows the
// message of the last action. The next action hides it.

import { rocket } from "./datastar.js";

/** The failure of the action that a `datastar-fetch` event reports, "" for no failure, or null for no change. */
function failureOf({ type, argsRaw }) {
    switch (type) {
        // A new action starts. It hides the message of the last action.
        case "started": return "";
        case "error": return argsRaw.status === "429" || argsRaw.status === "503" ? "busy" : "rejected";
        // Datastar sends a request again when the network fails, and stops after 10 times.
        case "retrying": return "offline";
        // A patch of a stream that still runs, or the end of a request, does not change the message.
        default: return null;
    }
}

rocket("request-failure", {
    mode: "light",
    setup({ host, cleanup }) {
        const show = (event) => {
            const failure = failureOf(event.detail);
            if (failure !== null) for (const message of host.children) message.hidden = message.dataset.failure !== failure;
        };
        document.addEventListener("datastar-fetch", show);
        cleanup(() => document.removeEventListener("datastar-fetch", show));
    },
});
