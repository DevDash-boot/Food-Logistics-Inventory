// 하나만 고르는 알약 버튼 묶음
function Chips({ label, options, value, onChange }) {
  return (
    <div className="bd-chips" role="group" aria-label={label}>
      <span className="bd-chips-label" aria-hidden="true">
        {label}
      </span>
      {options.map(([code, text]) => (
        <button key={code} type="button" aria-pressed={value === code} onClick={() => onChange(code)}>
          {text}
        </button>
      ))}
    </div>
  )
}

export default Chips
