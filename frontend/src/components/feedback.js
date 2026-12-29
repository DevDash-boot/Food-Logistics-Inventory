// 화면 어디서나 부르는 확인 창과 토스트 알림
import './feedback.css'

const TOAST_MS = 3500

const element = (tag, className, text) => {
  const node = document.createElement(tag)
  node.className = className
  if (text) node.textContent = text
  return node
}

// window.confirm 대신 쓰는 확인 창, 확인이면 true
export function confirmDialog(message, { danger = false } = {}) {
  return new Promise((resolve) => {
    const dialog = element('dialog', 'confirm-dialog')
    const text = element('p', 'confirm-text', message)
    text.id = 'confirm-text'
    dialog.setAttribute('aria-labelledby', text.id)

    const form = element('form', 'confirm-actions')
    form.method = 'dialog'
    const cancel = element('button', 'confirm-cancel', '취소')
    cancel.value = 'cancel'
    const ok = element('button', danger ? 'confirm-ok is-danger' : 'confirm-ok', '확인')
    ok.value = 'ok'
    form.append(cancel, ok)
    dialog.append(text, form)

    // 뒤로 가기로 화면이 바뀌면 취소 처리
    const leave = () => dialog.close('cancel')
    window.addEventListener('popstate', leave)
    dialog.addEventListener('close', () => {
      window.removeEventListener('popstate', leave)
      dialog.remove()
      resolve(dialog.returnValue === 'ok')
    })

    document.body.append(dialog)
    dialog.showModal()
    // 되돌리기 어려운 작업은 취소에 초점
    ;(danger ? cancel : ok).focus()
  })
}

let stack

// 잠깐 보였다 사라지는 성공 알림
export function toast(message) {
  if (!message) return
  if (!stack) {
    stack = element('div', 'toast-stack')
    stack.setAttribute('role', 'status')
    stack.popover = 'manual'
    document.body.append(stack)
  }
  // 열려 있는 창보다 위에 다시 표시
  if (stack.matches(':popover-open')) stack.hidePopover()
  stack.showPopover()

  // 같은 문구는 하나만
  ;[...stack.children].filter((item) => item.dataset.message === message).forEach((item) => item.remove())

  const item = element('div', 'toast')
  item.dataset.message = message
  const close = element('button', 'toast-close', '✕')
  close.type = 'button'
  close.setAttribute('aria-label', '알림 닫기')
  close.addEventListener('click', () => item.remove())
  item.append(element('span', '', message), close)
  stack.append(item)
  setTimeout(() => item.remove(), TOAST_MS)
}
