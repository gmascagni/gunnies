(() => {
  const PT_PER_INCH = 72;
  const IN_PER_MOA_100 = 1.0471975512;
  const IN_PER_MIL_100 = 3.600;

  const OPTICS = [
    { name: 'Primary Arms SLx 4-14x44 FFP (ARC-2 MOA)', unit: 'MOA', click: 0.25, fp: 'FFP' },
    { name: 'Arken SH-4 Gen II 4-16x50 FFP (MIL)', unit: 'MIL', click: 0.10, fp: 'FFP' },
    { name: 'Arken SH-4 Gen II 4-16x50 FFP (MOA)', unit: 'MOA', click: 0.25, fp: 'FFP' },
    { name: 'Arken EP-5 5-25x56 FFP (MIL)', unit: 'MIL', click: 0.10, fp: 'FFP' },
    { name: 'Primary Arms SLx 4-14x44 FFP (ACSS MIL)', unit: 'MIL', click: 0.10, fp: 'FFP' },
    { name: 'Vortex Viper PST Gen II 5-25x50 (MRAD)', unit: 'MIL', click: 0.10, fp: 'FFP' },
    { name: 'Vortex Diamondback Tactical 6-24x50 (MOA)', unit: 'MOA', click: 0.25, fp: 'FFP' },
    { name: 'Nightforce ATACR 5-25x56 F1 (MIL-XT)', unit: 'MIL', click: 0.10, fp: 'FFP' },
    { name: 'Leupold Mark 5HD 5-25x56 (PR2-MIL)', unit: 'MIL', click: 0.10, fp: 'FFP' },
    { name: 'Leupold VX-5HD 3-15x44 (MOA)', unit: 'MOA', click: 0.25, fp: 'SFP' },
    { name: 'Bushnell Match Pro ED 5-30x56 (MIL)', unit: 'MIL', click: 0.10, fp: 'FFP' },
    { name: 'EOTech 512 / EXPS3 (1/2 MOA)', unit: 'MOA', click: 0.50, fp: '1x' }
  ];

  const PAPERS = {
    LETTER: { wIn: 8.5, hIn: 11.0, wPt: 612, hPt: 792, wPx: 2550, hPx: 3300, svgW: '8.5in', svgH: '11in' },
    A4: { wIn: 8.2677, hIn: 11.6929, wPt: 595.28, hPt: 841.89, wPx: 2480, hPx: 3508, svgW: '210mm', svgH: '297mm' }
  };

  const opticSelect = document.getElementById('optic-select');
  const unitSelect = document.getElementById('unit-select');
  const clickInput = document.getElementById('click-input');
  const zeroInput = document.getElementById('zero-input');
  const poiInput = document.getElementById('poi-offset-input');
  const rifleInput = document.getElementById('rifle-load-input');
  const svgStage = document.getElementById('svg-stage');
  const dialSummary = document.getElementById('dial-summary');

  let groupXIn = 0;
  let groupYIn = 0;

  OPTICS.forEach((o, idx) => {
    const opt = document.createElement('option');
    opt.value = String(idx);
    opt.textContent = `${o.name} (${o.click} ${o.unit})`;
    opticSelect.appendChild(opt);
  });

  function calculateGridSpacing(unit, D) {
    if (unit === 'MOA') {
      const one = IN_PER_MOA_100 * (D / 100);
      if (D >= 35) {
        return { unit, one, majorStep: 1.0, subStep: 0.5, boldStep: 2.0, majorIn: one, subIn: one * 0.5 };
      }
      return { unit, one, majorStep: 2.0, subStep: 1.0, boldStep: 4.0, majorIn: one * 2, subIn: one };
    }
    const one = IN_PER_MIL_100 * (D / 100);
    const sub = D < 35 ? 0.5 : 0.2;
    return { unit, one, majorStep: 1.0, subStep: sub, boldStep: 1.0, majorIn: one, subIn: one * sub };
  }

  function calculateTurretClicks(xIn, yIn, D, unit, clickVal) {
    const inPerUnit = (unit === 'MOA' ? IN_PER_MOA_100 : IN_PER_MIL_100) * (D / 100);
    const clicksX = Math.round(Math.abs(xIn) / inPerUnit / clickVal);
    const clicksY = Math.round(Math.abs(yIn) / inPerUnit / clickVal);
    const angX = clicksX * clickVal;
    const angY = clicksY * clickVal;
    const vDir = yIn < 0 ? 'UP' : 'DOWN';
    const hDir = xIn > 0 ? 'LEFT' : 'RIGHT';
    const vImpact = Math.abs(yIn) < 0.03 ? 'On Elevation' : `${Math.abs(yIn).toFixed(2)}" ${yIn < 0 ? 'Low' : 'High'}`;
    const hImpact = Math.abs(xIn) < 0.03 ? 'On Windage' : `${Math.abs(xIn).toFixed(2)}" ${xIn > 0 ? 'Right' : 'Left'}`;
    const parts = [];
    if (clicksY > 0) parts.push(`Dial ${vDir} ${clicksY} Clicks (${angY.toFixed(2)} ${unit})`);
    if (clicksX > 0) parts.push(`Dial ${hDir} ${clicksX} Clicks (${angX.toFixed(2)} ${unit})`);
    return `Group is ${vImpact}, ${hImpact} at ${D} yd → ${parts.length ? parts.join(' & ') : 'Zeroed!'}`;
  }

  function getState() {
    const optic = OPTICS[Number(opticSelect.value)] || OPTICS[0];
    const unit = unitSelect.value;
    const clickVal = Math.max(0.01, parseFloat(clickInput.value) || optic.click);
    const dist = parseFloat(document.querySelector('input[name="targetDist"]:checked')?.value || '50');
    const zero = parseFloat(zeroInput.value) || dist;
    const poiOffset = parseFloat(poiInput.value) || 0;
    const paperKey = document.querySelector('input[name="paperSize"]:checked')?.value || 'LETTER';
    return { optic, unit, clickVal, dist, zero, poiOffset, paper: PAPERS[paperKey], rifle: rifleInput.value.trim() };
  }

  function esc(s) {
    return String(s).replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;');
  }

  function buildSvg(includeGroupMarker) {
    const st = getState();
    const { wPt, hPt, svgW, svgH } = st.paper;
    const grid = calculateGridSpacing(st.unit, st.dist);
    const clicksPerMajor = Math.max(1, Math.round(grid.majorStep / st.clickVal));
    const m = 0.40 * PT_PER_INCH;
    const headerBot = m + 1.48 * PT_PER_INCH;
    const footerTop = hPt - m - 0.85 * PT_PER_INCH;
    const pad = 0.30 * PT_PER_INCH;
    const gL = m + pad, gR = wPt - m - pad, gT = headerBot + pad, gB = footerTop - pad;
    const cx = (gL + gR) * 0.5, cy = (gT + gB) * 0.5;
    const halfWIn = (gR - gL) / (2 * PT_PER_INCH);
    const halfHIn = (gB - gT) / (2 * PT_PER_INCH);
    const majPt = grid.majorIn * PT_PER_INCH;
    const subPt = grid.subIn * PT_PER_INCH;
    const dR = Math.max(16, Math.min(0.42 * PT_PER_INCH, majPt * 0.85));
    const inR = dR * 0.34;
    const banner = `${st.optic.name.toUpperCase()} • ${st.dist} YD (${st.unit})`;
    const bannerFont = banner.length > 42 ? 15 : 19;

    const lines = [];
    if (subPt >= 6) {
      const mx = Math.floor(halfWIn / grid.subIn), my = Math.floor(halfHIn / grid.subIn);
      for (let i = -mx; i <= mx; i++) if (i !== 0) lines.push(`<line x1="${(cx + i * subPt).toFixed(2)}" y1="${gT}" x2="${(cx + i * subPt).toFixed(2)}" y2="${gB}" stroke="#BDBDBD" stroke-width="0.45" stroke-dasharray="2.5,2.5"/>`);
      for (let j = -my; j <= my; j++) if (j !== 0) lines.push(`<line x1="${gL}" y1="${(cy + j * subPt).toFixed(2)}" x2="${gR}" y2="${(cy + j * subPt).toFixed(2)}" stroke="#BDBDBD" stroke-width="0.45" stroke-dasharray="2.5,2.5"/>`);
    }
    const mx = Math.floor(halfWIn / grid.majorIn), my = Math.floor(halfHIn / grid.majorIn);
    const boldRatio = Math.max(1, Math.round(grid.boldStep / grid.majorStep));
    for (let i = -mx; i <= mx; i++) {
      const x = (cx + i * majPt).toFixed(2);
      const sw = i === 0 ? 1.6 : (boldRatio > 1 && i % boldRatio === 0 ? 1.1 : 0.75);
      const col = i === 0 ? '#000' : (boldRatio > 1 && i % boldRatio === 0 ? '#222' : '#5A5A5A');
      lines.push(`<line x1="${x}" y1="${gT}" x2="${x}" y2="${gB}" stroke="${col}" stroke-width="${sw}"/>`);
      if (i !== 0) lines.push(`<text x="${x}" y="${(cy - 4).toFixed(2)}" text-anchor="middle" font-family="sans-serif" font-size="7.5" font-weight="bold" fill="#333">${Math.round(Math.abs(i) * grid.majorStep)}</text>`);
    }
    for (let j = -my; j <= my; j++) {
      const y = (cy + j * majPt).toFixed(2);
      const sw = j === 0 ? 1.6 : (boldRatio > 1 && j % boldRatio === 0 ? 1.1 : 0.75);
      const col = j === 0 ? '#000' : (boldRatio > 1 && j % boldRatio === 0 ? '#222' : '#5A5A5A');
      lines.push(`<line x1="${gL}" y1="${y}" x2="${gR}" y2="${y}" stroke="${col}" stroke-width="${sw}"/>`);
      if (j !== 0) lines.push(`<text x="${(cx + 10).toFixed(2)}" y="${(cy + j * majPt + 3).toFixed(2)}" font-family="sans-serif" font-size="7.5" font-weight="bold" fill="#333">${Math.round(Math.abs(j) * grid.majorStep)}</text>`);
    }

    let poiSvg = '';
    if (Math.abs(st.poiOffset) >= 0.05) {
      const poiY = cy - st.poiOffset * PT_PER_INCH;
      const bh = 0.25 * PT_PER_INCH;
      poiSvg = `<rect x="${(cx - bh).toFixed(2)}" y="${(poiY - bh).toFixed(2)}" width="${(bh * 2).toFixed(2)}" height="${(bh * 2).toFixed(2)}" fill="none" stroke="#166534" stroke-width="1.6" stroke-dasharray="5,3"/>
        <circle cx="${cx.toFixed(2)}" cy="${poiY.toFixed(2)}" r="2.5" fill="#166534"/>
        <text x="${(cx + bh + 6).toFixed(2)}" y="${(poiY + 3).toFixed(2)}" font-family="sans-serif" font-size="8.5" font-weight="bold" fill="#166534">POI (${st.poiOffset >= 0 ? '+' : ''}${st.poiOffset.toFixed(2)}" for ${st.zero} yd zero)</text>`;
    }

    let grpSvg = '';
    if (includeGroupMarker && (Math.abs(groupXIn) > 0.02 || Math.abs(groupYIn) > 0.02)) {
      const gx = cx + groupXIn * PT_PER_INCH;
      const gy = cy - groupYIn * PT_PER_INCH;
      grpSvg = `<circle cx="${gx.toFixed(2)}" cy="${gy.toFixed(2)}" r="10" fill="rgba(220,38,38,0.22)" stroke="#DC2626" stroke-width="1.8"/>
        <circle cx="${gx.toFixed(2)}" cy="${gy.toFixed(2)}" r="2.2" fill="#DC2626"/>`;
    }

    const barY = footerTop + 14;
    const today = new Date().toISOString().slice(0, 10);
    return {
      cx, cy, wPt, hPt,
      svg: `<?xml version="1.0" encoding="UTF-8"?>
<svg xmlns="http://www.w3.org/2000/svg" width="${svgW}" height="${svgH}" viewBox="0 0 ${wPt.toFixed(2)} ${hPt.toFixed(2)}">
  <rect width="100%" height="100%" fill="#FFFFFF"/>
  <rect x="${m}" y="${m}" width="${(wPt - 2 * m).toFixed(2)}" height="${(headerBot - m).toFixed(2)}" fill="none" stroke="#000" stroke-width="1"/>
  <text x="${(wPt * 0.5).toFixed(2)}" y="${(m + 23).toFixed(2)}" text-anchor="middle" font-family="sans-serif" font-size="${bannerFont}" font-weight="bold" fill="#000">${esc(banner)}</text>
  <line x1="${m}" y1="${(m + 32).toFixed(2)}" x2="${(wPt - m).toFixed(2)}" y2="${(m + 32).toFixed(2)}" stroke="#000" stroke-width="1.5"/>
  <text x="${(m + 8).toFixed(2)}" y="${(m + 47).toFixed(2)}" font-family="sans-serif" font-size="8.5" font-weight="bold" fill="#000">GUNNIES BALLISTICS ZERO TARGET</text>
  <text x="${(wPt - m - 8).toFixed(2)}" y="${(m + 47).toFixed(2)}" text-anchor="end" font-family="sans-serif" font-size="8.5" font-weight="bold" fill="#000">1 Grid = ${grid.majorStep.toFixed(1)} ${st.unit} = ${clicksPerMajor} Clicks (${st.clickVal.toFixed(2)} ${st.unit}/clk)</text>
  <text x="${(m + 8).toFixed(2)}" y="${(m + 64).toFixed(2)}" font-family="sans-serif" font-size="8.2" fill="#222">Optic: ${esc(st.optic.name)} (${st.optic.fp})</text>
  <text x="${(wPt * 0.54).toFixed(2)}" y="${(m + 64).toFixed(2)}" font-family="sans-serif" font-size="8.2" font-weight="bold" fill="#000">Target: ${st.dist} yd  |  Zero: ${st.zero} yd</text>
  <text x="${(m + 8).toFixed(2)}" y="${(m + 81).toFixed(2)}" font-family="sans-serif" font-size="8.2" fill="#222">Rifle / Load: ${esc(st.rifle || '___________________________')}</text>
  <text x="${(wPt * 0.54).toFixed(2)}" y="${(m + 81).toFixed(2)}" font-family="sans-serif" font-size="8.2" fill="#222">Date: ${today}</text>
  <text x="${(m + 8).toFixed(2)}" y="${(m + 98).toFixed(2)}" font-family="sans-serif" font-size="8.2" fill="#222">Temp / Wind: _______________________</text>
  <text x="${(wPt * 0.54).toFixed(2)}" y="${(m + 98).toFixed(2)}" font-family="sans-serif" font-size="8.2" fill="#222">Notes: ___________________________</text>
  <defs><clipPath id="gc"><rect x="${gL}" y="${gT}" width="${(gR - gL).toFixed(2)}" height="${(gB - gT).toFixed(2)}"/></clipPath></defs>
  <g clip-path="url(#gc)">
    ${lines.join('\n    ')}
    <polygon points="${cx.toFixed(2)},${(cy - dR).toFixed(2)} ${(cx + dR).toFixed(2)},${cy.toFixed(2)} ${cx.toFixed(2)},${(cy + dR).toFixed(2)} ${(cx - dR).toFixed(2)},${cy.toFixed(2)}" fill="#EA580C" stroke="#000" stroke-width="1.5"/>
    <polygon points="${cx.toFixed(2)},${(cy - inR).toFixed(2)} ${(cx + inR).toFixed(2)},${cy.toFixed(2)} ${cx.toFixed(2)},${(cy + inR).toFixed(2)} ${(cx - inR).toFixed(2)},${cy.toFixed(2)}" fill="#FFFFFF" stroke="#000" stroke-width="1"/>
    ${poiSvg}
    ${grpSvg}
  </g>
  <rect x="${gL}" y="${gT}" width="${(gR - gL).toFixed(2)}" height="${(gB - gT).toFixed(2)}" fill="none" stroke="#000" stroke-width="1.6"/>
  <text x="${cx.toFixed(2)}" y="${(gT - 7).toFixed(2)}" text-anchor="middle" font-family="sans-serif" font-size="8.2" font-weight="bold" fill="#000">▲ IMPACT HIGH → DIAL DOWN (${clicksPerMajor} clks / ${grid.majorStep} ${st.unit}) ▲</text>
  <text x="${cx.toFixed(2)}" y="${(gB + 14).toFixed(2)}" text-anchor="middle" font-family="sans-serif" font-size="8.2" font-weight="bold" fill="#000">▼ IMPACT LOW → DIAL UP (${clicksPerMajor} clks / ${grid.majorStep} ${st.unit}) ▼</text>
  <text transform="translate(${(gL - 8).toFixed(2)},${cy.toFixed(2)}) rotate(-90)" text-anchor="middle" font-family="sans-serif" font-size="8.2" font-weight="bold" fill="#000">◀ IMPACT LEFT → DIAL RIGHT</text>
  <text transform="translate(${(gR + 8).toFixed(2)},${cy.toFixed(2)}) rotate(90)" text-anchor="middle" font-family="sans-serif" font-size="8.2" font-weight="bold" fill="#000">IMPACT RIGHT → DIAL LEFT ▶</text>
  <line x1="${m}" y1="${barY}" x2="${m + 72}" y2="${barY}" stroke="#000" stroke-width="1.6"/>
  <line x1="${m}" y1="${barY - 6}" x2="${m}" y2="${barY + 6}" stroke="#000" stroke-width="1.6"/>
  <line x1="${m + 36}" y1="${barY - 4}" x2="${m + 36}" y2="${barY + 4}" stroke="#000" stroke-width="1"/>
  <line x1="${m + 72}" y1="${barY - 6}" x2="${m + 72}" y2="${barY + 6}" stroke="#000" stroke-width="1.6"/>
  <text x="${m + 82}" y="${barY + 3}" font-family="sans-serif" font-size="8.5" font-weight="bold" fill="#000">VERIFY SCALE: Must measure exactly 1.00 inch / 25.4 mm</text>
  <text x="${m}" y="${barY + 20}" font-family="sans-serif" font-size="8" fill="#333">Print at 100% scale (disable 'Fit to Page'). Grid: ${grid.majorIn.toFixed(4)}" per major square at ${st.dist} yd.</text>
</svg>`
    };
  }

  let lastMeta = null;
  function render() {
    lastMeta = buildSvg(true);
    svgStage.innerHTML = lastMeta.svg;
    const st = getState();
    if (Math.abs(groupXIn) > 0.02 || Math.abs(groupYIn) > 0.02) {
      dialSummary.textContent = calculateTurretClicks(groupXIn, groupYIn, st.dist, st.unit, st.clickVal);
    } else {
      dialSummary.textContent = 'Click anywhere on the target below where your 3-shot group landed.';
    }
  }

  opticSelect.addEventListener('change', () => {
    const o = OPTICS[Number(opticSelect.value)] || OPTICS[0];
    unitSelect.value = o.unit;
    clickInput.value = String(o.click);
    render();
  });

  document.getElementById('target-form').addEventListener('input', render);
  document.getElementById('target-form').addEventListener('change', render);

  svgStage.addEventListener('click', (e) => {
    if (!lastMeta) return;
    const rect = svgStage.getBoundingClientRect();
    const clickPtX = ((e.clientX - rect.left) / rect.width) * lastMeta.wPt;
    const clickPtY = ((e.clientY - rect.top) / rect.height) * lastMeta.hPt;
    const dxIn = (clickPtX - lastMeta.cx) / PT_PER_INCH;
    const dyIn = -(clickPtY - lastMeta.cy) / PT_PER_INCH;
    if (Math.hypot(dxIn, dyIn) < 0.15) {
      groupXIn = 0; groupYIn = 0;
    } else {
      groupXIn = dxIn; groupYIn = dyIn;
    }
    render();
  });

  document.getElementById('btn-print').addEventListener('click', () => {
    const clean = buildSvg(false);
    svgStage.innerHTML = clean.svg;
    window.print();
    render();
  });

  document.getElementById('btn-svg').addEventListener('click', () => {
    const st = getState();
    const slug = st.optic.name.replace(/[^A-Za-z0-9]+/g, '_').replace(/^_|_$/g, '').slice(0, 32);
    const blob = new Blob([buildSvg(false).svg], { type: 'image/svg+xml' });
    const a = document.createElement('a');
    a.href = URL.createObjectURL(blob);
    a.download = `ZeroTarget_${slug}_${st.dist}yd.svg`;
    a.click();
    URL.revokeObjectURL(a.href);
  });

  document.getElementById('btn-png').addEventListener('click', () => {
    const st = getState();
    const slug = st.optic.name.replace(/[^A-Za-z0-9]+/g, '_').replace(/^_|_$/g, '').slice(0, 32);
    const svgBlob = new Blob([buildSvg(false).svg], { type: 'image/svg+xml;charset=utf-8' });
    const url = URL.createObjectURL(svgBlob);
    const img = new Image();
    img.onload = () => {
      const canvas = document.createElement('canvas');
      canvas.width = st.paper.wPx;
      canvas.height = st.paper.hPx;
      const ctx = canvas.getContext('2d');
      ctx.fillStyle = '#FFFFFF';
      ctx.fillRect(0, 0, canvas.width, canvas.height);
      ctx.drawImage(img, 0, 0, canvas.width, canvas.height);
      URL.revokeObjectURL(url);
      canvas.toBlob((pngBlob) => {
        if (!pngBlob) return;
        const a = document.createElement('a');
        a.href = URL.createObjectURL(pngBlob);
        a.download = `ZeroTarget_${slug}_${st.dist}yd_300dpi.png`;
        a.click();
        URL.revokeObjectURL(a.href);
      }, 'image/png');
    };
    img.src = url;
  });

  render();
})();
