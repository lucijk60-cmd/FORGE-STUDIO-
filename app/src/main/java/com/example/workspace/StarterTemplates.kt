package com.example.workspace

import com.example.data.model.TargetType

data class StarterTemplateSpec(
    val id: String,
    val title: String,
    val badge: String,
    val description: String,
    val projectName: String,
    val targetType: TargetType,
    val framework: String,
    val files: List<Pair<String, String>>,
    val architectureSummary: String
)

object StarterTemplates {

    const val ECO_SUSTAINABILITY_ID = "eco_sustainability"

    fun all(): List<StarterTemplateSpec> = listOf(ecoSustainabilityTemplate())

    fun findById(id: String): StarterTemplateSpec? = all().firstOrNull { it.id == id }

    private fun ecoSustainabilityTemplate(): StarterTemplateSpec = StarterTemplateSpec(
        id = ECO_SUSTAINABILITY_ID,
        title = "VerdantPulse — Eco Sustainability Platform",
        badge = "Biophilic · Interactive",
        description = "Organic biophilic landing page with live carbon footprint calculator, verified impact metrics, and certification seals in earth tones & forest greens.",
        projectName = "VerdantPulse Eco Platform",
        targetType = TargetType.WEB,
        framework = "HTML + CSS + Biophilic SVG",
        architectureSummary = "Self-contained biophilic sustainability landing page using earth-tone CSS tokens (#1B4332 forest, #40916C moss, #BC6C25 terracotta, #F7F4EC raw linen), custom organic SVG contour waves and botanical leaf illustrations, interactive CO2e calculator, timeframe-switchable impact metrics, and interactive certification badges.",
        files = listOf(
            "index.html" to ECO_INDEX_HTML,
            "styles.css" to ECO_STYLES_CSS,
            "app.js" to ECO_APP_JS
        )
    )
}

private const val ECO_INDEX_HTML = """<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>VerdantPulse — Regenerative Sustainability Platform</title>
  <link rel="stylesheet" href="styles.css" />
</head>
<body>
  <header class="site-header">
    <div class="container header-inner">
      <a href="#top" class="brand">
        <svg class="brand-mark" viewBox="0 0 40 40" aria-hidden="true">
          <circle cx="20" cy="20" r="19" fill="#1B4332" />
          <path d="M12 26C12 16 19 11 29 11C29 21 24 28 14 28" fill="#74C69D" />
          <path d="M14 28C17 22 21 18 27 14" stroke="#F7F4EC" stroke-width="2" stroke-linecap="round" fill="none" />
        </svg>
        <span class="brand-name">VerdantPulse</span>
      </a>
      <nav class="nav-links" aria-label="Primary navigation">
        <a href="#calculator">Calculator</a>
        <a href="#impact">Impact</a>
        <a href="#certifications">Certifications</a>
      </nav>
    </div>
  </header>

  <main id="top">
    <!-- Biophilic Hero Section -->
    <section class="hero">
      <svg class="hero-botanical hero-botanical-left" viewBox="0 0 260 260" aria-hidden="true">
        <path d="M30,220 C35,120 110,45 225,35 C210,145 145,215 30,220 Z" fill="#D8E2DC" opacity="0.55" />
        <path d="M40,210 C85,155 145,105 215,50" stroke="#52796F" stroke-width="2.5" stroke-linecap="round" fill="none" opacity="0.5" />
      </svg>
      <svg class="hero-botanical hero-botanical-right" viewBox="0 0 280 280" aria-hidden="true">
        <path d="M240,240 C130,235 55,165 40,45 C155,60 225,130 240,240 Z" fill="#E9DFCE" opacity="0.8" />
        <circle cx="195" cy="82" r="34" fill="#BC6C25" opacity="0.14" />
      </svg>

      <div class="container hero-grid">
        <div class="hero-copy">
          <span class="eyebrow-pill">Regenerative Climate Intelligence · Est. 2021</span>
          <h1>Measure your footprint. Restore living ecosystems.</h1>
          <p class="hero-subtitle">
            VerdantPulse connects transparent lifecycle carbon accounting with watershed reforestation,
            soil-carbon agriculture, and auditable corporate stewardship.
          </p>
          <div class="hero-actions">
            <a href="#calculator" class="btn btn-primary">Try Carbon Calculator</a>
            <a href="#impact" class="btn btn-outline">Explore Verified Impact</a>
          </div>
          <div class="hero-trust-strip">
            <span><strong>1,420+</strong> Regenerative Partners</span>
            <span class="dot">•</span>
            <span><strong>100%</strong> Ledger-Audited Offsets</span>
          </div>
        </div>

        <!-- Carbon Footprint Calculator Preview -->
        <aside id="calculator" class="calculator-card" aria-label="Carbon Footprint Calculator Preview">
          <div class="calc-header">
            <div>
              <span class="calc-kicker">Interactive Preview</span>
              <h2>Carbon Footprint Calculator</h2>
            </div>
            <span class="calc-status-badge" id="calcRatingBadge">Moderate</span>
          </div>

          <div class="calc-readout">
            <div class="calc-number-wrap">
              <span class="calc-number" id="totalCo2Value">4.8</span>
              <span class="calc-unit">tCO₂e / year</span>
            </div>
            <div class="calc-target-row">
              <span>2030 Sustainable Target: <strong>2.0 t</strong></span>
              <span id="treesNeededText">38 native trees to balance</span>
            </div>
            <div class="progress-track" role="progressbar" aria-valuemin="0" aria-valuemax="12" aria-valuenow="4.8">
              <div class="progress-fill" id="co2ProgressFill" style="width: 40%;"></div>
            </div>
          </div>

          <div class="calc-controls">
            <label class="slider-group">
              <span class="slider-label">
                <span>Home Electricity</span>
                <strong id="electricityLabel">260 kWh / mo</strong>
              </span>
              <input type="range" id="electricityInput" min="50" max="900" step="10" value="260" />
            </label>

            <label class="slider-group">
              <span class="slider-label">
                <span>Vehicle Commute</span>
                <strong id="commuteLabel">110 km / wk</strong>
              </span>
              <input type="range" id="commuteInput" min="0" max="450" step="10" value="110" />
            </label>

            <label class="slider-group">
              <span class="slider-label">
                <span>Annual Flights</span>
                <strong id="flightsLabel">2 flights / yr</strong>
              </span>
              <input type="range" id="flightsInput" min="0" max="12" step="1" value="2" />
            </label>

            <div class="diet-group">
              <span class="diet-title">Dietary Pattern</span>
              <div class="diet-pills" role="group" aria-label="Dietary pattern">
                <button type="button" class="diet-pill" data-diet="plant">Plant-Forward</button>
                <button type="button" class="diet-pill active" data-diet="balanced">Balanced</button>
                <button type="button" class="diet-pill" data-diet="high">High-Meat</button>
              </div>
            </div>
          </div>

          <div class="calc-footer">
            <button type="button" id="simulateOffsetBtn" class="btn btn-terracotta btn-full">
              Simulate Native Canopy Offset
            </button>
            <p class="calc-feedback" id="calcFeedback">
              Switching 50% of grid use to community solar saves ~0.7 tCO₂e/year.
            </p>
          </div>
        </aside>
      </div>

      <!-- Organic SVG Wave Divider -->
      <svg class="wave-divider" viewBox="0 0 1440 90" preserveAspectRatio="none" aria-hidden="true">
        <path d="M0,36 C280,92 620,2 960,52 C1180,82 1330,44 1440,20 L1440,90 L0,90 Z" fill="#EDE5D5" />
      </svg>
    </section>

    <!-- Impact Metrics Section -->
    <section id="impact" class="impact-section">
      <div class="container">
        <div class="section-head">
          <div>
            <span class="section-kicker">Audited Field Telemetry</span>
            <h2>Measurable Ecological Impact</h2>
          </div>
          <div class="timeframe-toggle" role="group" aria-label="Metric timeframe">
            <button type="button" class="toggle-btn active" data-period="annual">2026 Annual</button>
            <button type="button" class="toggle-btn" data-period="cumulative">Cumulative</button>
          </div>
        </div>

        <div class="metrics-grid">
          <article class="metric-card">
            <div class="metric-icon-wrap green">
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M17 8C8 10 5.9 16.17 3.82 21.34L5.71 22l1-2.3A4.49 4.49 0 0 0 8 20C19 20 22 3 22 3c-1 2-8 2.25-13 3.25S2 11.5 2 13.5s1.75 3.75 1.75 3.75" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>
            </div>
            <p class="metric-value" data-annual="148,920 t" data-cumulative="612,400 t">148,920 t</p>
            <h3>CO₂e Sequestered</h3>
            <p class="metric-note">Soil &amp; old-growth agroforestry verified under Verra VCS.</p>
          </article>

          <article class="metric-card">
            <div class="metric-icon-wrap moss">
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M12 22v-7m0 0-5-5m5 5 5-5M12 3a6 6 0 0 0-6 6c0 3 2 5 6 6 4-1 6-3 6-6a6 6 0 0 0-6-6z" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/></svg>
            </div>
            <p class="metric-value" data-annual="2.4M" data-cumulative="9.8M">2.4M</p>
            <h3>Native Trees Restored</h3>
            <p class="metric-note">89.4% 3-year sapling survival across 14 watersheds.</p>
          </article>

          <article class="metric-card">
            <div class="metric-icon-wrap clay">
              <svg viewBox="0 0 24 24" aria-hidden="true"><circle cx="12" cy="12" r="5" fill="none" stroke="currentColor" stroke-width="1.8"/><path d="M12 1v2m0 18v2M4.22 4.22l1.42 1.42m12.72 12.72 1.42 1.42M1 12h2m18 0h2M4.22 19.78l1.42-1.42M18.36 5.64l1.42-1.42" stroke="currentColor" stroke-width="1.8" stroke-linecap="round"/></svg>
            </div>
            <p class="metric-value" data-annual="94.2%" data-cumulative="91.7%">94.2%</p>
            <h3>Clean Grid Match</h3>
            <p class="metric-note">24/7 hourly renewable energy certificates across partner nodes.</p>
          </article>

          <article class="metric-card">
            <div class="metric-icon-wrap bark">
              <svg viewBox="0 0 24 24" aria-hidden="true"><path d="M2 12s3-7 10-7 10 7 10 7-3 7-10 7S2 12 2 12z" fill="none" stroke="currentColor" stroke-width="1.8"/><circle cx="12" cy="12" r="3" fill="none" stroke="currentColor" stroke-width="1.8"/></svg>
            </div>
            <p class="metric-value" data-annual="610 t" data-cumulative="2,890 t">610 t</p>
            <h3>Plastic Diverted</h3>
            <p class="metric-note">Circular coastal recovery converted into bio-composite packaging.</p>
          </article>
        </div>
      </div>
    </section>

    <!-- Certification Badges Section -->
    <section id="certifications" class="cert-section">
      <div class="container">
        <div class="section-head">
          <div>
            <span class="section-kicker">Third-Party Assurance</span>
            <h2>Independent Sustainability Certifications</h2>
          </div>
          <p class="cert-hint" id="certDetailBanner">Tap any certification seal to inspect audit scope.</p>
        </div>

        <div class="badges-grid">
          <button type="button" class="cert-badge-card active" data-detail="Certified B Corporation (Impact Score: 118.4 / 200) — Audited social &amp; environmental governance renewed March 2026.">
            <svg class="cert-seal" viewBox="0 0 64 64" aria-hidden="true">
              <circle cx="32" cy="32" r="29" fill="#1B4332" stroke="#74C69D" stroke-width="2" />
              <text x="32" y="38" text-anchor="middle" fill="#F7F4EC" font-size="24" font-weight="700" font-family="Georgia, serif">B</text>
            </svg>
            <span class="cert-title">Certified B Corp</span>
            <span class="cert-meta">Score 118.4 · Verified</span>
          </button>

          <button type="button" class="cert-badge-card" data-detail="1% for the Planet Member — Minimum 1% of gross platform revenue audited annually for grassroots watershed nonprofits.">
            <svg class="cert-seal" viewBox="0 0 64 64" aria-hidden="true">
              <circle cx="32" cy="32" r="29" fill="#2D6A4F" stroke="#D8F3DC" stroke-width="2" />
              <text x="32" y="38" text-anchor="middle" fill="#F7F4EC" font-size="20" font-weight="700" font-family="system-ui, sans-serif">1%</text>
            </svg>
            <span class="cert-title">1% for the Planet</span>
            <span class="cert-meta">Annual Revenue Pledge</span>
          </button>

          <button type="button" class="cert-badge-card" data-detail="CarbonNeutral® Protocol — Scope 1, 2, and operational Scope 3 emissions measured and retired quarterly.">
            <svg class="cert-seal" viewBox="0 0 64 64" aria-hidden="true">
              <circle cx="32" cy="32" r="29" fill="#BC6C25" stroke="#F7F4EC" stroke-width="2" />
              <path d="M22 33l6 6 14-14" fill="none" stroke="#F7F4EC" stroke-width="4" stroke-linecap="round" stroke-linejoin="round" />
            </svg>
            <span class="cert-title">CarbonNeutral®</span>
            <span class="cert-meta">Scope 1–3 Net Zero</span>
          </button>

          <button type="button" class="cert-badge-card" data-detail="ISO 14001 &amp; FSC Chain-of-Custody — Environmental management &amp; 100% recycled/FSC-certified fiber supply.">
            <svg class="cert-seal" viewBox="0 0 64 64" aria-hidden="true">
              <circle cx="32" cy="32" r="29" fill="#3F372C" stroke="#DDA15E" stroke-width="2" />
              <path d="M32 16c6 8 10 14 10 20a10 10 0 1 1-20 0c0-6 4-12 10-20z" fill="#74C69D" />
            </svg>
            <span class="cert-title">ISO 14001 &amp; FSC</span>
            <span class="cert-meta">Chain of Custody</span>
          </button>
        </div>
      </div>
    </section>
  </main>

  <footer class="site-footer">
    <div class="container footer-inner">
      <p><strong>VerdantPulse</strong> · Built for transparent climate stewardship.</p>
      <p class="footer-note">Offline-ready biophilic template · Earth tones &amp; regenerative green palette</p>
    </div>
  </footer>

  <script src="app.js"></script>
</body>
</html>
"""

private const val ECO_STYLES_CSS = """:root {
  --linen: #F7F4EC;
  --sand: #EDE5D5;
  --clay-soft: #E5D7C3;
  --forest: #1B4332;
  --moss: #2D6A4F;
  --sage: #52796F;
  --leaf: #74C69D;
  --mint-soft: #D8F3DC;
  --terracotta: #BC6C25;
  --ochre: #DDA15E;
  --bark: #2B251F;
  --bark-muted: #5E5549;
  --card-bg: #FCFBF7;
  --border-earth: rgba(43, 37, 31, 0.12);
}

*, *::before, *::after {
  box-sizing: border-box;
}

html {
  scroll-behavior: smooth;
}

body {
  margin: 0;
  font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
  background-color: var(--linen);
  color: var(--bark);
  line-height: 1.55;
}

.container {
  width: min(1120px, 92%);
  margin: 0 auto;
}

/* Header */
.site-header {
  position: sticky;
  top: 0;
  z-index: 20;
  background: rgba(247, 244, 236, 0.92);
  backdrop-filter: blur(10px);
  border-bottom: 1px solid var(--border-earth);
}

.header-inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 0;
  gap: 12px;
}

.brand {
  display: inline-flex;
  align-items: center;
  gap: 10px;
  text-decoration: none;
  color: var(--forest);
  font-weight: 700;
  font-size: 1.1rem;
}

.brand-mark {
  width: 34px;
  height: 34px;
}

.nav-links {
  display: flex;
  gap: 16px;
}

.nav-links a {
  text-decoration: none;
  color: var(--bark-muted);
  font-size: 0.92rem;
  font-weight: 600;
}

.nav-links a:hover {
  color: var(--forest);
}

/* Hero */
.hero {
  position: relative;
  overflow: hidden;
  padding-top: 40px;
  background: radial-gradient(circle at 12% 18%, rgba(116, 198, 157, 0.18), transparent 46%),
              radial-gradient(circle at 88% 10%, rgba(221, 161, 94, 0.18), transparent 42%),
              var(--linen);
}

.hero-botanical {
  position: absolute;
  pointer-events: none;
  z-index: 0;
}

.hero-botanical-left {
  top: -30px;
  left: -60px;
  width: 240px;
}

.hero-botanical-right {
  bottom: 50px;
  right: -60px;
  width: 260px;
}

.hero-grid {
  position: relative;
  z-index: 1;
  display: grid;
  grid-template-columns: 1fr;
  gap: 28px;
  padding-bottom: 42px;
  align-items: start;
}

@media (min-width: 860px) {
  .hero-grid {
    grid-template-columns: 1.05fr 0.95fr;
    gap: 36px;
    padding: 20px 0 54px;
  }
}

.eyebrow-pill {
  display: inline-block;
  padding: 6px 14px;
  border-radius: 999px;
  background: var(--mint-soft);
  color: var(--forest);
  font-size: 0.8rem;
  font-weight: 700;
  letter-spacing: 0.02em;
  border: 1px solid rgba(27, 67, 50, 0.14);
}

h1 {
  font-family: Georgia, "Times New Roman", serif;
  font-size: clamp(2rem, 4.5vw, 3.15rem);
  line-height: 1.12;
  color: var(--forest);
  margin: 16px 0 14px;
  letter-spacing: -0.02em;
}

.hero-subtitle {
  font-size: 1.04rem;
  color: var(--bark-muted);
  max-width: 56ch;
  margin: 0 0 22px;
}

.hero-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 12px;
  margin-bottom: 20px;
}

.btn {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-height: 46px;
  padding: 10px 20px;
  border-radius: 999px;
  font-weight: 600;
  font-size: 0.95rem;
  text-decoration: none;
  cursor: pointer;
  border: 1.5px solid transparent;
  transition: transform 0.16s ease, background-color 0.16s ease;
}

.btn:active {
  transform: scale(0.98);
}

.btn-primary {
  background: var(--forest);
  color: var(--linen);
}

.btn-outline {
  background: transparent;
  color: var(--forest);
  border-color: rgba(27, 67, 50, 0.35);
}

.btn-terracotta {
  background: var(--terracotta);
  color: #FFFFFF;
}

.btn-full {
  width: 100%;
}

.hero-trust-strip {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  font-size: 0.88rem;
  color: var(--sage);
}

/* Carbon Calculator Card */
.calculator-card {
  background: var(--card-bg);
  border: 1px solid var(--border-earth);
  border-radius: 26px;
  padding: 22px;
  box-shadow: 0 16px 38px rgba(27, 67, 50, 0.08);
}

.calc-header {
  display: flex;
  justify-content: space-between;
  align-items: flex-start;
  gap: 12px;
  margin-bottom: 14px;
}

.calc-kicker {
  display: block;
  font-size: 0.75rem;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  color: var(--terracotta);
}

.calc-header h2 {
  margin: 2px 0 0;
  font-size: 1.25rem;
  color: var(--forest);
}

.calc-status-badge {
  padding: 5px 12px;
  border-radius: 999px;
  font-size: 0.78rem;
  font-weight: 700;
  background: var(--sand);
  color: var(--forest);
}

.calc-readout {
  background: linear-gradient(135deg, #1B4332, #2D6A4F);
  color: var(--linen);
  border-radius: 18px;
  padding: 16px;
  margin-bottom: 16px;
}

.calc-number-wrap {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.calc-number {
  font-size: 2.35rem;
  font-weight: 800;
  line-height: 1;
}

.calc-unit {
  font-size: 0.92rem;
  opacity: 0.88;
}

.calc-target-row {
  display: flex;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 6px;
  font-size: 0.8rem;
  margin: 8px 0 10px;
  color: var(--mint-soft);
}

.progress-track {
  height: 9px;
  border-radius: 999px;
  background: rgba(255, 255, 255, 0.22);
  overflow: hidden;
}

.progress-fill {
  height: 100%;
  border-radius: 999px;
  background: linear-gradient(90deg, #74C69D, #DDA15E);
  transition: width 0.22s ease;
}

.calc-controls {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.slider-group {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.slider-label {
  display: flex;
  justify-content: space-between;
  font-size: 0.88rem;
  color: var(--bark);
}

input[type="range"] {
  width: 100%;
  accent-color: var(--moss);
  cursor: pointer;
}

.diet-title {
  display: block;
  font-size: 0.86rem;
  font-weight: 600;
  margin-bottom: 6px;
}

.diet-pills {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
}

.diet-pill {
  min-height: 40px;
  border-radius: 12px;
  border: 1px solid var(--border-earth);
  background: var(--linen);
  color: var(--bark);
  font-size: 0.82rem;
  font-weight: 600;
  cursor: pointer;
}

.diet-pill.active {
  background: var(--forest);
  color: var(--linen);
  border-color: var(--forest);
}

.calc-footer {
  margin-top: 16px;
}

.calc-feedback {
  margin: 10px 0 0;
  font-size: 0.84rem;
  color: var(--sage);
  text-align: center;
}

.wave-divider {
  display: block;
  width: 100%;
  height: 54px;
}

/* Impact Metrics */
.impact-section {
  background: var(--sand);
  padding: 46px 0 54px;
}

.section-head {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  align-items: flex-end;
  gap: 14px;
  margin-bottom: 24px;
}

.section-kicker {
  display: block;
  font-size: 0.78rem;
  font-weight: 700;
  text-transform: uppercase;
  letter-spacing: 0.06em;
  color: var(--terracotta);
}

.section-head h2 {
  margin: 4px 0 0;
  font-family: Georgia, "Times New Roman", serif;
  font-size: clamp(1.5rem, 3vw, 2.1rem);
  color: var(--forest);
}

.timeframe-toggle {
  display: inline-flex;
  background: var(--linen);
  border: 1px solid var(--border-earth);
  border-radius: 999px;
  padding: 4px;
}

.toggle-btn {
  border: none;
  background: transparent;
  padding: 8px 14px;
  border-radius: 999px;
  font-size: 0.84rem;
  font-weight: 600;
  color: var(--bark-muted);
  cursor: pointer;
}

.toggle-btn.active {
  background: var(--forest);
  color: var(--linen);
}

.metrics-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 16px;
}

.metric-card {
  background: var(--card-bg);
  border: 1px solid var(--border-earth);
  border-radius: 22px;
  padding: 20px;
}

.metric-icon-wrap {
  width: 44px;
  height: 44px;
  border-radius: 14px;
  display: grid;
  place-items: center;
  margin-bottom: 12px;
}

.metric-icon-wrap svg {
  width: 22px;
  height: 22px;
}

.metric-icon-wrap.green { background: var(--mint-soft); color: var(--forest); }
.metric-icon-wrap.moss { background: #DDE9DF; color: var(--moss); }
.metric-icon-wrap.clay { background: #F4E1CD; color: var(--terracotta); }
.metric-icon-wrap.bark { background: #E5DED2; color: var(--bark); }

.metric-value {
  margin: 0;
  font-size: 1.9rem;
  font-weight: 800;
  color: var(--forest);
}

.metric-card h3 {
  margin: 4px 0 6px;
  font-size: 1.02rem;
  color: var(--bark);
}

.metric-note {
  margin: 0;
  font-size: 0.85rem;
  color: var(--bark-muted);
}

/* Certification Badges */
.cert-section {
  background: var(--linen);
  padding: 50px 0 58px;
}

.cert-hint {
  margin: 0;
  font-size: 0.9rem;
  color: var(--moss);
  font-weight: 600;
  max-width: 52ch;
}

.badges-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(210px, 1fr));
  gap: 14px;
}

.cert-badge-card {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  gap: 8px;
  padding: 20px 14px;
  border-radius: 22px;
  background: var(--card-bg);
  border: 1.5px solid var(--border-earth);
  cursor: pointer;
  transition: border-color 0.16s ease, transform 0.16s ease;
}

.cert-badge-card.active {
  border-color: var(--forest);
  background: #F2F7F3;
}

.cert-seal {
  width: 58px;
  height: 58px;
}

.cert-title {
  font-weight: 700;
  font-size: 1rem;
  color: var(--forest);
}

.cert-meta {
  font-size: 0.82rem;
  color: var(--bark-muted);
}

/* Footer */
.site-footer {
  background: var(--forest);
  color: var(--linen);
  padding: 24px 0;
}

.footer-inner {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 10px;
  font-size: 0.88rem;
}

.footer-note {
  margin: 0;
  color: var(--mint-soft);
}
"""

private const val ECO_APP_JS = """(function () {
  const electricityInput = document.getElementById("electricityInput");
  const commuteInput = document.getElementById("commuteInput");
  const flightsInput = document.getElementById("flightsInput");

  const electricityLabel = document.getElementById("electricityLabel");
  const commuteLabel = document.getElementById("commuteLabel");
  const flightsLabel = document.getElementById("flightsLabel");
  const totalCo2Value = document.getElementById("totalCo2Value");
  const treesNeededText = document.getElementById("treesNeededText");
  const calcRatingBadge = document.getElementById("calcRatingBadge");
  const co2ProgressFill = document.getElementById("co2ProgressFill");
  const calcFeedback = document.getElementById("calcFeedback");
  const simulateOffsetBtn = document.getElementById("simulateOffsetBtn");

  let selectedDiet = "balanced";
  let offsetApplied = false;

  const dietBaseTonnes = {
    plant: 1.2,
    balanced: 2.1,
    high: 3.3
  };

  function recalculate() {
    const kwh = Number(electricityInput.value);
    const kmWeek = Number(commuteInput.value);
    const flights = Number(flightsInput.value);

    electricityLabel.textContent = kwh + " kWh / mo";
    commuteLabel.textContent = kmWeek + " km / wk";
    flightsLabel.textContent = flights + (flights === 1 ? " flight / yr" : " flights / yr");

    const powerTonnes = (kwh * 12 * 0.00042);
    const commuteTonnes = (kmWeek * 52 * 0.00018);
    const flightTonnes = (flights * 0.45);
    const dietTonnes = dietBaseTonnes[selectedDiet] || 2.1;

    let total = powerTonnes + commuteTonnes + flightTonnes + dietTonnes;
    if (offsetApplied) {
      total = Math.max(0.4, total * 0.42);
    }

    const rounded = total.toFixed(1);
    const trees = Math.max(4, Math.round(total * 8));
    totalCo2Value.textContent = rounded;
    treesNeededText.textContent = trees + " native trees to balance";

    const pct = Math.min(100, Math.max(8, (total / 12) * 100));
    co2ProgressFill.style.width = pct.toFixed(0) + "%";

    if (total <= 2.5) {
      calcRatingBadge.textContent = "Regenerative";
    } else if (total <= 5.5) {
      calcRatingBadge.textContent = "Moderate";
    } else {
      calcRatingBadge.textContent = "High Footprint";
    }
  }

  document.querySelectorAll(".diet-pill").forEach(function (btn) {
    btn.addEventListener("click", function () {
      document.querySelectorAll(".diet-pill").forEach(function (b) { b.classList.remove("active"); });
      btn.classList.add("active");
      selectedDiet = btn.getAttribute("data-diet") || "balanced";
      recalculate();
    });
  });

  [electricityInput, commuteInput, flightsInput].forEach(function (input) {
    input.addEventListener("input", function () {
      offsetApplied = false;
      simulateOffsetBtn.textContent = "Simulate Native Canopy Offset";
      recalculate();
    });
  });

  simulateOffsetBtn.addEventListener("click", function () {
    offsetApplied = !offsetApplied;
    if (offsetApplied) {
      simulateOffsetBtn.textContent = "Reset Offset Simulation";
      calcFeedback.textContent = "Offset plan active: 58% neutralized via watershed reforestation & community solar.";
    } else {
      simulateOffsetBtn.textContent = "Simulate Native Canopy Offset";
      calcFeedback.textContent = "Switching 50% of grid use to community solar saves ~0.7 tCO2e/year.";
    }
    recalculate();
  });

  document.querySelectorAll(".toggle-btn").forEach(function (btn) {
    btn.addEventListener("click", function () {
      document.querySelectorAll(".toggle-btn").forEach(function (b) { b.classList.remove("active"); });
      btn.classList.add("active");
      const period = btn.getAttribute("data-period") === "cumulative" ? "data-cumulative" : "data-annual";
      document.querySelectorAll(".metric-value").forEach(function (el) {
        el.textContent = el.getAttribute(period) || el.textContent;
      });
    });
  });

  const certBanner = document.getElementById("certDetailBanner");
  document.querySelectorAll(".cert-badge-card").forEach(function (card) {
    card.addEventListener("click", function () {
      document.querySelectorAll(".cert-badge-card").forEach(function (c) { c.classList.remove("active"); });
      card.classList.add("active");
      certBanner.textContent = card.getAttribute("data-detail") || "";
    });
  });

  recalculate();
})();
"""
