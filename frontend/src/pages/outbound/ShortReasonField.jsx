import { useState } from 'react'
import { SHORT_REASONS } from './status.js'

const CUSTOM = '기타'

// 부족 사유 선택. 목록에 없는 사유만 직접 적는다
function ShortReasonField({ label, value, onChange }) {
  const [custom, setCustom] = useState(value !== '' && !SHORT_REASONS.includes(value))

  return (
    <>
      <select
        className="ob-input"
        aria-label={`${label} 부족 사유`}
        value={custom ? CUSTOM : value}
        onChange={(e) => {
          setCustom(e.target.value === CUSTOM)
          onChange(e.target.value === CUSTOM ? '' : e.target.value)
        }}
      >
        <option value="">사유 선택</option>
        {SHORT_REASONS.map((reason) => (
          <option key={reason}>{reason}</option>
        ))}
        <option>{CUSTOM}</option>
      </select>
      {custom && (
        <input
          className="ob-input"
          aria-label={`${label} 기타 사유`}
          placeholder="사유 입력"
          maxLength={255}
          value={value}
          onChange={(e) => onChange(e.target.value)}
        />
      )}
    </>
  )
}

export default ShortReasonField
