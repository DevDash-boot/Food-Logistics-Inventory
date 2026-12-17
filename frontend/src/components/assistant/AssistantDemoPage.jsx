// AI 도우미 연습 화면. 개발 서버에서만 열린다: http://localhost:5173/assistant-demo
// React 업무 화면에 입력란이 생기기 전까지 지시창을 시험해 보는 용도다. 저장하지 않는다.
import { useState } from 'react'

const INITIAL = { quantity: '10', price: '1000', dueDate: '2026-12-24', storage: '냉장', memo: '' }

// 입력란 몇 개와 현재 state를 보여 주는 연습 화면
function AssistantDemoPage() {
  const [form, setForm] = useState(INITIAL)
  const change = (e) => setForm({ ...form, [e.target.name]: e.target.value })
  const style = { display: 'flex', flexDirection: 'column', gap: 4, marginBottom: 16 }

  return (
    <div style={{ maxWidth: 360 }}>
      <h1>AI 도우미 연습 화면</h1>
      <label style={style}>
        수량
        <input type="number" name="quantity" value={form.quantity} onChange={change} />
      </label>
      <label style={style}>
        단가
        <input type="number" name="price" value={form.price} onChange={change} />
      </label>
      <label style={style}>
        납기일
        <input type="date" name="dueDate" value={form.dueDate} onChange={change} />
      </label>
      <label style={style}>
        보관 방식
        <select name="storage" value={form.storage} onChange={change}>
          <option>상온</option>
          <option>냉장</option>
          <option>냉동</option>
        </select>
      </label>
      <label style={style}>
        메모
        <textarea name="memo" value={form.memo} onChange={change} />
      </label>
      <p>React state (실제로 저장될 값)</p>
      <pre data-testid="state">{JSON.stringify(form, null, 2)}</pre>
    </div>
  )
}

export default AssistantDemoPage
