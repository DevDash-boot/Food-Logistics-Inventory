import './design-switcher.css'

// 화면 아래에 떠서 시안을 바꾸는 막대(시안 비교용)
function DesignSwitcher({ options, value, onChange }) {
  return (
    <div className="ds" role="group" aria-label="디자인 시안 선택">
      <span className="ds-title">시안</span>
      {options.map((option, index) => (
        <button
          key={option.id}
          type="button"
          className="ds-btn"
          aria-pressed={value === option.id}
          title={option.note}
          onClick={() => onChange(option.id)}
        >
          {index + 1}. {option.label}
        </button>
      ))}
    </div>
  )
}

export default DesignSwitcher
