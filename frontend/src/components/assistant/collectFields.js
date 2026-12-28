// [기능] 지금 화면의 입력란을 모아 API의 fields 모양으로 만든다

const SKIP_TYPES = new Set([
  'password', 'hidden', 'file', 'checkbox', 'radio',
  'submit', 'button', 'reset', 'image', 'range', 'color',
])
const SENSITIVE = /비밀번호|카드|계좌|password|card|account number/i
const MAX_FIELDS = 50 // 서버의 요청 제한과 같다
// 서버의 길이 제한
const MAX_VALUE_LENGTH = 10000
const MAX_OPTIONS = 500
const MAX_OPTION_LENGTH = 200

// label 요소에서 이름 글자만 뽑는다
function textOf(node) {
  const copy = node.cloneNode(true)
  // label 안에 든 입력란, 선택지, AI가 붙인 표시는 이름이 아니다
  copy.querySelectorAll('input, select, textarea, .assistant-before').forEach((n) => n.remove())
  return copy.textContent.replace(/\s+/g, ' ').trim()
}

// 입력란의 이름을 찾는다 (aria-label, label, placeholder 순)
function labelOf(element) {
  const fromLabel = element.labels?.length ? textOf(element.labels[0]) : ''
  return element.getAttribute('aria-label') || fromLabel || element.placeholder || ''
}

// HTML 입력란 종류를 서버의 FieldType으로 바꾼다
function typeOf(element) {
  if (element.tagName === 'SELECT') return 'SELECT'
  if (element.type === 'number') return 'NUMBER'
  if (element.type === 'date') return 'DATE'
  if (element.type === 'datetime-local') return 'DATETIME'
  return 'TEXT'
}

// option에 보이는 글자를 꺼낸다
function optionText(option) {
  return option.textContent.trim()
}

// fields: 서버에 보낼 목록, elements: fieldId로 실제 입력란을 다시 찾기 위한 Map
// 창이 열려 있으면 뒤 화면은 조작할 수 없으므로 창 안의 입력란만 모은다
export function collectFields(root = document.querySelector('main dialog[open]') ?? document.querySelector('main')) {
  const fields = []
  const elements = new Map()
  if (!root) return { fields, elements }

  for (const element of root.querySelectorAll('input, select, textarea')) {
    if (fields.length >= MAX_FIELDS) break
    if (element.closest('.assistant')) continue
    if (SKIP_TYPES.has(element.type) || element.multiple) continue
    if (element.matches(':disabled') || element.readOnly) continue
    if (element.getClientRects().length === 0) continue

    // 이름을 알 수 없는 입력란은 AI가 고를 근거가 없으므로 보내지 않는다
    const label = labelOf(element)
    if (!label || SENSITIVE.test(`${label} ${element.name} ${element.autocomplete}`)) continue
    if (/^cc-/.test(element.autocomplete)) continue

    let fieldId = element.name || element.id || 'field'
    for (let n = 2, base = fieldId; elements.has(fieldId); n += 1) {
      fieldId = `${base}-${n}`
    }

    // 선택 입력란은 사용자에게 보이는 글자로 주고받는다
    const isSelect = element.tagName === 'SELECT'
    const value = isSelect
      ? (element.selectedOptions[0] ? optionText(element.selectedOptions[0]) : '')
      : element.value
    // 잘린 글로 덮어쓰지 않도록 긴 입력란 제외
    if (value.length > MAX_VALUE_LENGTH) continue
    const options = isSelect
      ? [...element.options]
        .filter((o) => !o.disabled)
        .map(optionText)
        .filter((text) => text.length <= MAX_OPTION_LENGTH)
        .slice(0, MAX_OPTIONS)
      : null

    fields.push({ fieldId, label, type: typeOf(element), value, options })
    elements.set(fieldId, element)
  }
  return { fields, elements }
}
