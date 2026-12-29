// [기능] 변경안 적용, 강조, 되돌리기. 저장 버튼은 누르지 않는다

// 입력란 -> { original: 적용 전 값, badge: "이전: 10" 표시 }
const applied = new Map()
// 적용 한 번마다 바꾼 칸과 그 직전 값
const history = []

// 입력란에 값을 넣고 React가 알아차리게 이벤트를 발생시킨다
function setValue(element, value) {
  const prototype = Object.getPrototypeOf(element)
  Object.getOwnPropertyDescriptor(prototype, 'value').set.call(element, value)
  element.dispatchEvent(new Event('input', { bubbles: true }))
  element.dispatchEvent(new Event('change', { bubbles: true }))
}

// 여러 칸을 한 번에 넣으면 setForm({ ...form }) 방식의 화면에서 마지막 값만 남는다.
// 한 칸 넣을 때마다 React가 state를 반영할 틈을 준다.
function nextTick() {
  return new Promise((resolve) => setTimeout(resolve, 0))
}

// 실제로 넣을 값을 구한다 (select는 보이는 글자를 option value로 변환)
function rawValue(element, after) {
  if (element.tagName !== 'SELECT') return after
  const option = [...element.options].find((o) => !o.disabled && o.textContent.trim() === after)
  return option ? option.value : null
}

function mark(element, original, before) {
  const badge = document.createElement('small')
  badge.className = 'assistant-before'
  badge.textContent = `이전: ${before || '(비어 있음)'}`
  element.insertAdjacentElement('afterend', badge)
  element.classList.add('assistant-changed')
  applied.set(element, { original, badge })
}

// 입력란 하나의 강조와 이전 값 표시를 지운다
function unmark(element) {
  applied.get(element)?.badge.remove()
  element.classList.remove('assistant-changed')
  applied.delete(element)
}

// 넣지 못한 변경안의 개수를 돌려준다
export async function applyChanges(changes, elements) {
  let failed = 0
  const step = []
  for (const change of changes) {
    await nextTick()
    const element = elements.get(change.fieldId)
    const value = element?.isConnected ? rawValue(element, change.after) : null
    if (value === null || element.disabled || element.readOnly) {
      failed += 1
      continue
    }
    const previous = element.value
    setValue(element, value)
    if (element.value !== value) {
      // 브라우저가 형식이 맞지 않는 값을 거절한 경우
      setValue(element, previous)
      failed += 1
      continue
    }
    step.push({ element, previous })
    // 같은 칸을 두 번 바꿔도 되돌리면 맨 처음 값으로 간다
    if (!applied.has(element)) {
      mark(element, previous, change.before)
    }
  }
  if (step.length > 0) history.push(step)
  return failed
}

// 되돌릴 변경이 남아 있는지 알려 준다
export function hasApplied() {
  return applied.size > 0
}

// 마지막 적용 한 번만 되돌린다
export async function undoLastChange() {
  const step = history.pop() ?? []
  for (const { element, previous } of [...step].reverse()) {
    await nextTick()
    if (element.isConnected) setValue(element, previous)
    // 앞선 적용에서 바꾼 적 없는 칸만 강조를 지운다
    if (!history.some((s) => s.some((c) => c.element === element))) unmark(element)
  }
}

export async function undoChanges() {
  history.length = 0
  for (const [element, { original }] of [...applied]) {
    await nextTick()
    if (element.isConnected) setValue(element, original)
    unmark(element)
  }
}

// 값은 그대로 두고 강조만 지운다 (저장했거나 화면을 떠날 때)
export function clearMarks() {
  history.length = 0
  for (const element of [...applied.keys()]) unmark(element)
}
