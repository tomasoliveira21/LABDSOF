import { createRoot } from "react-dom/client";
import App from "./App";
import OfflineEvent from "./session/OfflineEvent";
import { forgetEvent, offlineEvent } from "./session/weakNetwork";
import "./styles.css";

const { pathname, search, hash } = window.location;
if (pathname === "/demo" || pathname === "/demo/") {
  window.history.replaceState(null, "", "/" + search + hash);
}

const root = document.getElementById("root");
if (root) {
  if (document.documentElement.hasAttribute("data-offline")) {
    createRoot(root).render(<OfflineEvent copy={offlineEvent(pathname)} />);
  } else {
    forgetEvent();
    createRoot(root).render(<App />);
    if (import.meta.env.PROD && "serviceWorker" in navigator) {
      void navigator.serviceWorker.register("/sw.js").catch(() => {
        // The current page still works in memory if the browser blocks storage.
      });
    }
  }
}
