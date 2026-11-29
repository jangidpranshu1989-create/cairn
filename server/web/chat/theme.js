// Runs before first paint so the saved theme never flashes.
(() => { const t = localStorage.getItem('cairn.theme'); if (t) document.documentElement.dataset.theme = t; })();
