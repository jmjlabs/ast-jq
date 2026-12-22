(function () {
  const badge = document.getElementById("wasmStatus");
  const term = document.getElementById("terminalOut");
  const countBadge = document.getElementById("countBadge");
  const filterEl = document.getElementById("filterExpr");
  const fmtEl = document.getElementById("formatFlag");
  const viewEl = document.getElementById("panelView");
  const srcEl = document.getElementById("jsonSource");

  const presets = {
    select: '.repos[] | select(.done and .loc > 600) | {service: .name, stack: .lang}',
    agg: '[.repos[].loc] | {total_loc: add, min_loc: min, max_loc: max}',
    unique: '[.repos[].tags[]] | unique',
    sort: '.repos | sort_by(.loc) | reverse | map(.name)',
    fallback: '.region // "ap-south-kochi"'
  };

  document.querySelectorAll("[data-preset]").forEach((btn) => {
    btn.addEventListener("click", () => {
      const f = presets[btn.dataset.preset];
      if (!f) return;
      filterEl.value = f;
      evaluate();
    });
  });

  fmtEl.addEventListener("change", evaluate);
  viewEl.addEventListener("change", evaluate);
  document.getElementById("evalBtn").addEventListener("click", evaluate);

  function evaluate() {
    if (typeof window.jmjDemoDispatch !== "function") return;
    const fmt = fmtEl.value;
    const res = JSON.parse(window.jmjDemoDispatch(JSON.stringify({
      filter: filterEl.value,
      source: srcEl.value,
      compact: fmt === "compact" ? "true" : "false",
      raw_output: fmt === "raw" ? "true" : "false"
    })));

    if (!res.ok) {
      countBadge.textContent = "Query Error";
      term.textContent = "JqException:\n  " + res.error;
      document.getElementById("mOk").textContent = "ERROR";
      document.getElementById("mCount").textContent = "0";
      return;
    }

    countBadge.textContent = res.result_count + " Emitted Item(s)";
    document.getElementById("mOk").textContent = "OK";
    document.getElementById("mCount").textContent = res.result_count;

    if (viewEl.value === "ast") {
      term.textContent = "--- Compiled Filter Pipeline AST ---\n" + res.filter_ast;
    } else {
      term.textContent = res.output || "(empty stream)";
    }
  }

  try {
    if (typeof main === "function") {
      main([]);
    }
    badge.textContent = "TeaVM Java AOT Active";
    badge.classList.add("ready");
    evaluate();
  } catch (err) {
    badge.textContent = "TeaVM Boot Error";
    term.textContent = "Failed to initialize teavm.js: " + err.message;
  }
})();
