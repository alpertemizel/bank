// Mock Banka demosunu TestHub'a kurar ve bir kez çalıştırır (Faz 5b-2).
//
// Kurduğu şeyler (hepsi TestHub'ın kendi REST API'si üzerinden; veritabanına doğrudan dokunmaz):
//   API       "Mock Banka (demo)": OpenAPI tanımı, LOCAL ortamı, OAuth2 kimlik bilgisi, 7 test
//   Veri seti "Transfer kuralları (demo)": mimari belgedeki 6 satır
//   Senaryo   "Para transferi (demo)": bakiye → oluştur → onayla → durum (sorgula) → son bakiye (formül),
//             temizlikte transferi geri al. Veri setinin her satırı için bir kez çalışır.
//
// Neden migration değil de script? Flyway migration'ları her ortamda (UAT dahil) çalışır; demo verisi oralara
// girmemeli. Script ise yalnızca elle çalıştırıldığı yere kurar.
//
// Kullanım (proje kökünden; Mock Banka ve TestHub "mock-bank" profiliyle açık olmalı):
//   node mock-bank\demo\setup-demo.mjs                       kurar ve senaryoyu çalıştırır
//   node mock-bank\demo\setup-demo.mjs --replace             demo kayıtları varsa önce siler, yeniden kurar
//   node mock-bank\demo\setup-demo.mjs --testhub http://localhost:8081 --mockbank http://localhost:8090
//
// Giriş: sistem yöneticisi hesabıyla (API oluşturmak yalnızca onun işi). Kullanıcı adı ve şifre sorulur; sormadan
// çalışsın istenirse TESTHUB_USERNAME ve TESTHUB_PASSWORD ortam değişkenlerinden okunur.
//
// Çıkış kodu: senaryo geçtiyse 0, kaldıysa ya da kurulum hata verdiyse 1.

import { readFile } from 'node:fs/promises'
import { createInterface } from 'node:readline/promises'
import { Writable } from 'node:stream'
import { fileURLToPath } from 'node:url'

const args = process.argv.slice(2)
const option = (name, fallback) => {
  const i = args.indexOf(name)
  return i >= 0 && args[i + 1] ? args[i + 1] : fallback
}
const TESTHUB = option('--testhub', 'http://localhost:8080').replace(/\/$/, '')
const MOCKBANK = option('--mockbank', 'http://localhost:8090').replace(/\/$/, '')
const REPLACE = args.includes('--replace')

const PROJECT = 'Mock Banka (demo)'
const DATASET = 'Transfer kuralları (demo)'
const SCENARIO = 'Para transferi (demo)'
const SPEC = fileURLToPath(new URL('../src/main/resources/static/openapi.json', import.meta.url))

// ---------------------------------------------------------------------------------------------------------------
// HTTP yardımcıları

class HttpError extends Error {
  constructor(method, url, status, body) {
    super(`${method} ${url} → ${status}: ${typeof body === 'string' ? body : JSON.stringify(body)}`)
    this.status = status
    this.body = body
  }
}

async function call(method, url, body, headers = {}) {
  const init = { method, headers }
  if (body instanceof FormData) {
    init.body = body
  } else if (body !== undefined) {
    init.body = JSON.stringify(body)
    init.headers['Content-Type'] = 'application/json'
  }
  let response
  try {
    response = await fetch(url, init)
  } catch (e) {
    throw new Error(`${url} adresine bağlanılamadı (${e.cause?.code ?? e.message}). Uygulama açık mı?`)
  }
  if (url.startsWith(TESTHUB)) keepCookies(response)
  const text = await response.text()
  let json
  try {
    json = text ? JSON.parse(text) : null
  } catch {
    json = text
  }
  if (response.status >= 400) {
    throw new HttpError(method, url, response.status, json)
  }
  return json
}

// TestHub oturumu çerezle yürür. Tarayıcının kendiliğinden yaptığını burada elle yapıyoruz: gelen çerezleri sakla, her
// istekte geri gönder; XSRF-TOKEN çerezini ayrıca başlığa yaz (CSRF önlemi).
const cookies = new Map()

function keepCookies(response) {
  for (const line of response.headers.getSetCookie()) {
    const [pair] = line.split(';')
    const i = pair.indexOf('=')
    cookies.set(pair.slice(0, i), pair.slice(i + 1))
  }
}

const testhub = (method, path, body) => call(method, `${TESTHUB}${path}`, body, {
  Cookie: [...cookies].map(([name, value]) => `${name}=${value}`).join('; '),
  'X-XSRF-TOKEN': cookies.get('XSRF-TOKEN') ?? '',
})

// Sorar; secret: yazılanlar ekrana basılmaz.
async function ask(question, secret = false) {
  process.stdout.write(question)
  const silent = new Writable({ write: (chunk, encoding, done) => done() })
  const reader = createInterface({ input: process.stdin, output: secret ? silent : process.stdout, terminal: process.stdin.isTTY })
  const answer = await reader.question('')
  reader.close()
  if (secret) console.log()
  return answer.trim()
}

async function signIn() {
  const session = await testhub('GET', '/api/auth/session')
  if (session.setupRequired) throw new Error('Önce TestHub\'ı tarayıcıda açıp ilk yöneticiyi oluşturun.')
  const username = process.env.TESTHUB_USERNAME ?? await ask('TestHub kullanıcı adı: ')
  const password = process.env.TESTHUB_PASSWORD ?? await ask('Şifre: ', true)
  const { user } = await testhub('POST', '/api/auth/login', { username, password })
  if (!user.admin) throw new Error(`"${user.username}" sistem yöneticisi değil; demoyu yalnızca sistem yöneticisi kurabilir.`)
}
const step = (text) => console.log(`\n▸ ${text}`)
const ok = (text) => console.log(`  ✓ ${text}`)

// ---------------------------------------------------------------------------------------------------------------
// Testler. Gövdedeki "{{data.tutar}}": veri setinde tutar NUMBER olduğu için JSON'a tırnaksız sayı olarak yazılır.

const JSON_HEADER = [{ name: 'Content-Type', value: 'application/json' }]
const status = (code) => ({ type: 'STATUS', operator: 'EQUALS', expected: String(code) })
const jsonEquals = (target, expected, formula = false) =>
  ({ type: 'JSON_PATH', target, operator: 'EQUALS', expected, formula })
const extract = (variable, expression, optional = false) =>
  ({ variable, source: 'JSON_PATH', expression, optional })
const TRANSFER_ID = { transactionId: '{{steps.transferOlustur.islemNo}}' }

const TESTS = {
  hesapListesi: {
    name: 'Hesap listesi',
    description: 'Regresyon demosu: iki kez çalıştırın, sonra Mock Banka\'yı V2 moduna alıp tekrar çalıştırın.',
    method: 'GET', path: '/api/accounts', regressionEnabled: true,
    assertions: [status(200), jsonEquals('$.accounts[0].id', 'ACC-1001')],
  },
  bakiye: {
    name: 'Bakiye',
    description: 'Tekrar deneme demosu: FLAKY modunda ilk istek 503 alır, ikinci deneme geçer.',
    method: 'GET', path: '/api/accounts/{accountId}/balance', pathParams: { accountId: 'ACC-1001' },
    retryAttempts: 1,
    assertions: [status(200)],
    extractions: [extract('bakiye', '$.balance')],
  },
  transferOlustur: {
    name: 'Transfer oluştur',
    description: 'Veri setinin satırıyla transfer ister. Başarılı satırda 201 ve işlem numarası, hatalı satırda 422 '
      + 've hata kodu beklenir. Çekilen değişkenler isteğe bağlı: reddedilen transferin yanıtında transactionId yoktur.',
    method: 'POST', path: '/api/transfers', headers: JSON_HEADER,
    body: JSON.stringify({
      sourceAccountId: 'ACC-1001', targetAccountId: 'ACC-2001',
      amount: '{{data.tutar}}', currency: '{{data.paraBirimi}}', description: '{{data.aciklama}}',
    }, null, 2),
    assertions: [
      status('{{data.beklenenHttp}}'),
      // Hatalı satırda gövde hata kodunu içermeli. Başarılı satırda beklenenHata boş: boş metni her gövde içerir.
      { type: 'BODY', operator: 'CONTAINS', expected: '{{data.beklenenHata}}' },
    ],
    extractions: [
      extract('islemNo', '$.transactionId', true),
      extract('tutar', '$.amount', true),
      extract('masraf', '$.fee', true),
    ],
  },
  transferOnayla: {
    name: 'Transfer onayla',
    method: 'POST', path: '/api/transfers/{transactionId}/confirm', pathParams: TRANSFER_ID,
    assertions: [status(200), jsonEquals('$.status', 'PROCESSING')],
  },
  transferDurumu: {
    name: 'Transfer durumu',
    method: 'GET', path: '/api/transfers/{transactionId}', pathParams: TRANSFER_ID,
    assertions: [status(200)],
    extractions: [extract('durum', '$.status')],
  },
  sonBakiye: {
    name: 'Son bakiye',
    description: 'Formül demosu: yeni bakiye = önceki bakiye − tutar − masraf (BigDecimal, kuruşu kuruşuna).',
    method: 'GET', path: '/api/accounts/{accountId}/balance', pathParams: { accountId: 'ACC-1001' },
    assertions: [
      status(200),
      jsonEquals('$.balance', '{{steps.bakiye.bakiye}} - {{steps.transferOlustur.tutar}} - {{steps.transferOlustur.masraf}}',
        true),
    ],
  },
  transferGeriAl: {
    name: 'Transfer geri al',
    description: 'Temizlik: başarılı transferi iade eder (tutar + masraf kaynağa döner).',
    method: 'POST', path: '/api/transfers/{transactionId}/cancel', pathParams: TRANSFER_ID,
    assertions: [status(200), jsonEquals('$.status', 'REVERSED')],
  },
}

// Mimari belgenin 5. bölümündeki tablo (mock-bank TransferTests.architectureDocumentDataset ile aynı).
const DATASET_ROWS = [
  ['Geçerli transfer', '1000', 'KGS', '201', ''],
  ['En düşük tutar', '1', 'KGS', '201', ''],
  ['Sıfır tutar', '0', 'KGS', '422', 'INVALID_AMOUNT'],
  ['Negatif tutar', '-500', 'KGS', '422', 'INVALID_AMOUNT'],
  ['Yetersiz bakiye', '999999999', 'KGS', '422', 'INSUFFICIENT_FUNDS'],
  ['Geçersiz para birimi', '1000', 'XXX', '422', 'INVALID_CURRENCY'],
]
const DATASET_COLUMNS = ['aciklama', 'tutar', 'paraBirimi', 'beklenenHttp', 'beklenenHata']

// Yalnızca başarılı satırlarda çalışan adımların koşulu.
const SUCCESS_ROW = '{{data.beklenenHttp}} == 201'

// ---------------------------------------------------------------------------------------------------------------

async function findByName(path, name) {
  const list = await testhub('GET', path)
  const items = Array.isArray(list) ? list : (list?.content ?? list?.items ?? [])
  return items.find((item) => item.name === name)
}

async function removeExisting() {
  const scenario = await findByName('/api/scenarios', SCENARIO)
  const dataset = await findByName('/api/datasets', DATASET)
  const project = await findByName('/api/projects', PROJECT)
  if (!scenario && !dataset && !project) {
    return
  }
  if (!REPLACE) {
    throw new Error(`Demo kayıtları zaten var (${[scenario && SCENARIO, dataset && DATASET, project && PROJECT]
      .filter(Boolean).join(', ')}). Silip yeniden kurmak için --replace ile çalıştırın.`)
  }
  step('Eski demo kayıtları siliniyor (--replace)')
  // Sıra önemli: senaryo testleri ve veri setini kullanır; önce o silinmeli.
  if (scenario) {
    await testhub('DELETE', `/api/scenarios/${scenario.id}`)
    ok(`senaryo silindi: ${SCENARIO}`)
  }
  if (dataset) {
    await testhub('DELETE', `/api/datasets/${dataset.id}`)
    ok(`veri seti silindi: ${DATASET}`)
  }
  if (project) {
    await testhub('DELETE', `/api/projects/${project.id}`)
    ok(`API silindi: ${PROJECT} (testleri ve ortamlarıyla)`)
  }
}

async function setUp() {
  step('Bağlantılar kontrol ediliyor')
  await call('GET', `${MOCKBANK}/admin/mode`)
  ok(`Mock Banka: ${MOCKBANK}`)
  await signIn()
  ok(`TestHub: ${TESTHUB}`)

  // Önce bu: demo zaten varsa ve --replace yoksa Mock Banka'ya dokunmadan durur.
  await removeExisting()

  await call('POST', `${MOCKBANK}/admin/reset`)
  ok('Mock Banka sıfırlandı (bakiyeler başlangıç değerinde, mod NORMAL)')

  step('API, tanım ve ortam')
  const project = await testhub('POST', '/api/projects', {
    name: PROJECT, description: 'Mock Banka demosu (mock-bank/demo/setup-demo.mjs ile kuruldu). Yalnızca sentetik veri.',
  })
  ok(`API: ${project.name} (#${project.id})`)
  const form = new FormData()
  form.append('file', new Blob([await readFile(SPEC)], { type: 'application/json' }), 'openapi.json')
  const spec = await testhub('POST', `/api/projects/${project.id}/api-specs`, form)
  ok(`OpenAPI: ${spec.title} ${spec.version}, ${spec.endpointCount} endpoint`)
  const environment = await testhub('POST', `/api/projects/${project.id}/environments`, {
    name: 'LOCAL', baseUrl: MOCKBANK,
  })
  ok(`ortam: LOCAL → ${MOCKBANK}`)
  await testhub('PUT', `/api/projects/${project.id}/environments/${environment.id}/credential`, {
    authType: 'OAUTH2_CLIENT_CREDENTIALS', tokenUrl: `${MOCKBANK}/oauth/token`,
    username: 'testhub', secret: 'testhub-secret',
  })
  try {
    const token = await testhub('POST', `/api/projects/${project.id}/environments/${environment.id}/credential/token-test`)
    ok(`OAuth2 token alındı (${token.maskedToken ?? 'maskeli'}, ${token.expiresIn ?? '?'} sn)`)
  } catch (e) {
    throw new Error(`Token alınamadı: ${e.message}\n  TestHub "mock-bank" profiliyle mi açık? Bu profil olmadan `
      + 'localhost adresleri SSRF koruması yüzünden engellenir.')
  }

  step('Testler')
  const ids = {}
  for (const [key, test] of Object.entries(TESTS)) {
    const saved = await testhub('POST', `/api/projects/${project.id}/test-cases`, test)
    ids[key] = saved.id
    ok(test.name)
  }

  step('Veri seti')
  const dataset = await testhub('POST', '/api/datasets', {
    name: DATASET,
    description: 'Mimari belgedeki transfer kuralları. beklenenHata boşsa transfer başarılı olmalı.',
    columns: DATASET_COLUMNS,
    rows: DATASET_ROWS.map((row) => Object.fromEntries(DATASET_COLUMNS.map((column, i) => [column, row[i]]))),
    columnTypes: { tutar: 'NUMBER', beklenenHttp: 'NUMBER' },
  })
  ok(`${dataset.name}: ${DATASET_ROWS.length} satır`)

  step('Senaryo')
  const request = (key, extra = {}) => ({ type: 'REQUEST', phase: 'MAIN', testCaseId: ids[key], key, ...extra })
  const scenario = await testhub('POST', '/api/scenarios', {
    name: SCENARIO,
    description: 'Uçtan uca para transferi; veri setinin her satırı için bir kez. Hatalı satırlarda yalnızca '
      + 'reddedildiği doğrulanır, sonraki adımlar koşul yüzünden atlanır.',
    datasetId: dataset.id,
    steps: [
      request('bakiye'),
      request('transferOlustur'),
      request('transferOnayla', { condition: SUCCESS_ROW }),
      request('transferDurumu', {
        type: 'POLL', condition: SUCCESS_ROW,
        untilCondition: "{{steps.transferDurumu.durum}} == 'SUCCESS'", pollIntervalMs: 1000, pollTimeoutMs: 10000,
      }),
      request('sonBakiye', { condition: SUCCESS_ROW }),
      // Temizlik her durumda çalışır; islemNo yoksa (reddedilen satır) kendiliğinden atlanır.
      request('transferGeriAl', { phase: 'CLEANUP' }),
    ],
  })
  ok(`${scenario.name} (#${scenario.id}), ${scenario.steps?.length ?? 6} adım`)
  return { project, environment, scenario }
}

async function runScenario({ project, environment, scenario }) {
  step('Senaryo çalıştırılıyor (her başarılı satırda ~3 sn işlem süresi beklenir)')
  const result = await testhub('POST', `/api/scenarios/${scenario.id}/run`, {
    environments: { [project.id]: environment.id },
  })
  const mark = { PASSED: '✓', FAILED: '✗', SKIPPED: '–', AMBIGUOUS: '?' }
  for (const iteration of result.iterations ?? []) {
    const steps = iteration.steps.map((s) => `${mark[s.status] ?? s.status} ${s.key}`).join('  ')
    console.log(`  ${mark[iteration.status] ?? iteration.status} ${String(iteration.index).padStart(2)}. `
      + `${iteration.data.aciklama.padEnd(22)} ${steps}`)
    for (const s of iteration.steps.filter((s) => s.status === 'FAILED' || s.status === 'AMBIGUOUS')) {
      const reasons = [s.message, s.result?.error,
        ...(s.result?.assertions ?? []).filter((a) => !a.passed).map((a) => `${a.type} ${a.target ?? ''}: ${a.message} (gerçek: ${a.actual})`),
        ...(s.result?.extractions ?? []).filter((e) => !e.passed).map((e) => `{{${e.variable}}}: ${e.message}`)]
        .filter(Boolean)
      console.log(`       ${s.key}: ${reasons.join(' | ')}`)
    }
  }
  if (result.cleanupWarning) {
    console.log(`  ! ${result.cleanupWarning}`)
  }
  console.log(`\n  Sonuç: ${result.passed ? 'GEÇTİ' : 'KALDI'} — ${result.passedIterations}/${result.totalIterations} satır`
    + (result.runId ? ` (çalıştırma #${result.runId})` : ''))
  return result.passed
}

try {
  const created = await setUp()
  const passed = await runScenario(created)
  console.log(`\nArayüzde: Senaryolar → "${SCENARIO}" · Çalıştırma geçmişi → Senaryo geçmişi`)
  process.exitCode = passed ? 0 : 1
} catch (e) {
  console.error(`\n✗ ${e.message}`)
  process.exitCode = 1
}
