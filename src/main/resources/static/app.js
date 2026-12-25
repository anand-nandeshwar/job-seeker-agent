// Shows that a form is being sent and stops a second click. Reading a resume with AI can take a minute.
document.addEventListener("submit", e => {
  const button = e.submitter || e.target.querySelector("button");
  if (e.target.method !== "post" || !button) return;
  if (e.target.dataset.sent) { e.preventDefault(); return; }
  e.target.dataset.sent = "1";
  button.classList.add("busy");
  button.setAttribute("aria-busy", "true");
});
// The browser's Back button can bring the page back as it was left.
addEventListener("pageshow", () => {
  document.querySelectorAll("form[data-sent]").forEach(f => delete f.dataset.sent);
  document.querySelectorAll(".busy").forEach(b => { b.classList.remove("busy"); b.removeAttribute("aria-busy"); });
});
