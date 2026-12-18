// CI işinden TestHub çalıştırması başlatır, bitmesini bekler, JUnit raporunu yazar (Faz 6b).
//
// Erişim anahtarı: TestHub'da "Hesabım" sayfasından alınır, TESTHUB_TOKEN ortam değişkeniyle verilir. Bilerek komut
// satırı seçeneği DEĞİL: komut satırı CI loglarında ve süreç listesinde görünür.
//
// Kullanım:
//   node ci/testhub-run.mjs --suite "Regresyon" --env DEV --junit testhub-report.xml
//   node ci/testhub-run.mjs --scenario "Para transferi" --env "Auth=DEV" --env "PayHub=TEST"
//
// Seçenekler:
//   --testhub URL         TestHub adresi; yoksa TESTHUB_URL ortam değişkeni, o da yoksa http://localhost:8080
//   --suite AD|NO         çalıştırılacak test seti (adı ya da numarası)
//   --scenario AD|NO      çalıştırılacak senaryo (--suite ile birlikte verilmez)
//   --env ORTAM           her API'de bu adlı ortam kullanılır; "API=ORTAM" yalnızca o API için (tekrarlanabilir)
//   --var AD=DEĞER        başlangıç değişkeni (tekrarlanabilir)
//   --junit DOSYA         JUnit XML raporunun yazılacağı yer
//   --timeout DAKİKA      bu süre dolunca çalıştırma iptal edilir (varsayılan 15)
//
// Sır içeren değişkeni --var ile VERMEYİN: komut satırı CI loglarında görünür. Ortam değişkeni kullanın:
//   TESTHUB_VAR_accessToken=...  →  {{accessToken}}
//
// Çıkış kodu: 0 geçti · 1 kaldı · 2 çalıştırılamadı (yanlış ad, TestHub kapalı, süre doldu...)
//
// Ek paket gerektirmez; Node 20+ yeter.

import { mkdir, writeFile } from 'node:fs/promises'
import { dirname } from 'node:path'
import { parseArgs } from 'node:util'

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms))

// Geçici ağ hatası ve "yer yok" (429) yanıtı için deneme sayısı ve arası.
const RETRIES = 10
const RETRY_WAIT_MS = 3000

const TOKEN = process.env.TESTHUB_TOKEN?.trim()

/** Kullanıcıya olduğu gibi gösterilecek hata; yığın izi (stack trace) yazılmaz. */
class RunError extends Error {}

// canRepeat: isteği yeniden göndermek zararsız mı? Okuma isteklerinde evet. Çalıştırmayı BAŞLATAN istekte bağlantı
// koparsa başladı mı bilinmez; tekrarlamak aynı seti iki kez çalıştırabilirdi. 429'da ise kesin başlamamıştır.
async function call(base, method, path, { body, canRepeat = method === 'GET' } = {}) {
  for (let attempt = 1; ; attempt++) {
    let response
    try {
      response = await fetch(base + path, {
        method,
        headers: {
          Authorization: `Bearer ${TOKEN}`,
          ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
        },
        // Yönlendirme izlenmez: anahtar, beklenmeyen bir adrese gitmesin.
        redirect: 'error',
        body: body === undefined ? undefined : JSON.stringify(body),
        signal: AbortSignal.timeout(30_000),
      })
    } catch (e) {
      const reason = e.cause?.code ?? e.message
      if (!canRepeat || attempt >= RETRIES) throw new RunError(`TestHub'a ulaşılamadı: ${base} (${reason})`)
      await sleep(RETRY_WAIT_MS)
      continue
    }
    if (response.ok) return response
    // 502-504: TestHub'ın önündeki vekil sunucu, uygulama yeniden başlarken böyle yanıt verir.
    const temporary = response.status === 429 || (canRepeat && [502, 503, 504].includes(response.status))
    if (temporary && attempt < RETRIES) {
      if (attempt === 1) console.log(`TestHub meşgul (HTTP ${response.status}); bekleniyor…`)
      await sleep(RETRY_WAIT_MS)
      continue
    }
    const problem = await response.json().catch(() => null)
    throw new RunError(problem?.detail ?? `${method} ${path} → HTTP ${response.status}`)
  }
}

const json = async (...args) => (await call(...args)).json()

// "AD=DEĞER" → [ad, değer]. Değerin içinde "=" olabilir (ör. Base64); yalnızca ilki ayırır.
function pair(text, option) {
  const i = text.indexOf('=')
  if (i < 1) throw new RunError(`${option} "AD=DEĞER" biçiminde olmalı: ${text}`)
  return [text.slice(0, i).trim(), text.slice(i + 1)]
}

function readOptions() {
  let values
  try {
    ;({ values } = parseArgs({
      options: {
        testhub: { type: 'string', default: process.env.TESTHUB_URL ?? 'http://localhost:8080' },
        suite: { type: 'string' },
        scenario: { type: 'string' },
        env: { type: 'string', multiple: true, default: [] },
        var: { type: 'string', multiple: true, default: [] },
        junit: { type: 'string' },
        timeout: { type: 'string', default: '15' },
      },
    }))
  } catch (e) {
    throw new RunError(e.message)
  }
  if (!values.suite === !values.scenario) throw new RunError('--suite ya da --scenario (yalnızca biri) verilmeli.')
  const timeoutMs = Number(values.timeout) * 60_000
  if (!(timeoutMs > 0)) throw new RunError(`--timeout dakika cinsinden pozitif bir sayı olmalı: ${values.timeout}`)

  const PREFIX = 'TESTHUB_VAR_'
  const variables = Object.fromEntries([
    ...Object.entries(process.env).filter(([k]) => k.startsWith(PREFIX)).map(([k, v]) => [k.slice(PREFIX.length), v]),
    ...values.var.map((v) => pair(v, '--var')),
  ])
  return { ...values, testhub: values.testhub.replace(/\/+$/, ''), timeoutMs, variables }
}

// Adı ya da numarasıyla bulur. Önce ad: adı "2026" olan bir set numara sanılmasın.
function find(items, wanted, what) {
  const found = items.find((i) => i.name === wanted) ?? items.find((i) => String(i.id) === wanted)
  if (found) return found
  throw new RunError(`${what} bulunamadı: "${wanted}". Olanlar: ${items.map((i) => i.name).join(', ') || 'yok'}`)
}

// Hedefin dokunduğu her API için ortam adını numarasına çevirir.
async function selectEnvironments(base, projects, options) {
  const forProject = new Map()
  let common = null
  for (const value of options) {
    if (value.includes('=')) forProject.set(...pair(value, '--env'))
    else common = value
  }
  const unknown = [...forProject.keys()].filter((name) => !projects.some((p) => p.name === name))
  if (unknown.length > 0) {
    throw new RunError(`--env: bu çalıştırmada olmayan API: ${unknown.join(', ')}. Olanlar: ${projects.map((p) => p.name).join(', ')}`)
  }
  const selected = {}
  for (const project of projects) {
    const name = forProject.get(project.name) ?? common
    if (name === null) throw new RunError(`"${project.name}" için ortam verilmedi (--env DEV ya da --env "${project.name}=DEV")`)
    const environments = await json(base, 'GET', `/api/projects/${project.id}/environments`)
    const found = environments.find((e) => e.name.toLowerCase() === name.toLowerCase())
    if (!found) {
      throw new RunError(`"${project.name}" API'sinde "${name}" ortamı yok. Olanlar: ${environments.map((e) => e.name).join(', ') || 'yok'}`)
    }
    selected[project.id] = found.id
  }
  return selected
}

async function main() {
  const options = readOptions()
  if (!TOKEN) {
    throw new RunError('TESTHUB_TOKEN tanımlı değil. TestHub\'da "Hesabım" sayfasından bir erişim anahtarı oluşturun.')
  }
  const base = options.testhub
  const path = options.suite ? '/api/test-suites' : '/api/scenarios'
  const target = find(await json(base, 'GET', path), options.suite ?? options.scenario, options.suite ? 'Test seti' : 'Senaryo')
  const environments = await selectEnvironments(base, target.projects, options.env)

  const { runId } = await json(base, 'POST', `${path}/${target.id}/run?async=true&trigger=CI`, {
    body: { environments, variables: options.variables },
  })
  console.log(`"${target.name}" başladı: çalıştırma #${runId} (${base}/api/runs/${runId})`)

  const cancel = () => call(base, 'POST', `/api/runs/${runId}/cancel`).catch(() => {})
  // CI işi iptal edilince süreç SIGTERM alır; çalıştırma TestHub'da sahipsiz sürmesin.
  for (const signal of ['SIGINT', 'SIGTERM']) {
    process.once(signal, () => {
      console.log('CI işi durduruldu; çalıştırma iptal ediliyor…')
      void cancel().then(() => process.exit(2))
    })
  }

  const deadline = Date.now() + options.timeoutMs
  let timedOut = false
  let shown = ''
  let summary
  for (;;) {
    ;({ summary } = await json(base, 'GET', `/api/runs/${runId}`))
    if (summary.status !== 'RUNNING') break
    const p = summary.progress
    const text = p ? `  ${p.done}/${p.total} ${p.unit}` : ''
    if (text !== shown) console.log((shown = text))
    if (!timedOut && Date.now() > deadline) {
      timedOut = true
      console.log(`Süre doldu (${options.timeout} dk); çalıştırma iptal ediliyor…`)
      await cancel()
    }
    // İptal istendiği halde bitmiyorsa (takılan istek, temizlik adımları) sonsuza dek bekleme.
    if (Date.now() > deadline + 120_000) throw new RunError(`Çalıştırma #${runId} iptale rağmen bitmedi.`)
    await sleep(2000)
  }

  if (options.junit) {
    const report = await call(base, 'GET', `/api/runs/${runId}/junit`)
    await mkdir(dirname(options.junit), { recursive: true })
    await writeFile(options.junit, Buffer.from(await report.arrayBuffer()))
    console.log(`JUnit raporu: ${options.junit}`)
  }

  const passed = summary.status === 'COMPLETED' && summary.passed
  const verdict = summary.status === 'COMPLETED' ? (passed ? 'GEÇTİ' : 'KALDI')
    : summary.status === 'CANCELLED' ? 'İPTAL EDİLDİ' : 'YARIDA KALDI'
  console.log(`${verdict} · ${summary.passedCount}/${summary.totalCount} · ${summary.environmentName} · ${summary.durationMs} ms`)
  if (passed) return 0
  return summary.status === 'COMPLETED' ? 1 : 2
}

// process.exit yerine exitCode: tamponda kalan çıktı (log satırları) yazılmadan süreç kapanmasın.
try {
  process.exitCode = await main()
} catch (e) {
  console.error(e instanceof RunError ? `HATA: ${e.message}` : e)
  process.exitCode = 2
}
