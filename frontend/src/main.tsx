import { createRoot } from "react-dom/client";
import App from "./App";
import "./styles.css";

const { pathname, search, hash } = window.location;
if (pathname === "/demo" || pathname === "/demo/") {
  window.history.replaceState(null, "", "/" + search + hash);
}

const root = document.getElementById("root");
if (root) createRoot(root).render(<App />);
