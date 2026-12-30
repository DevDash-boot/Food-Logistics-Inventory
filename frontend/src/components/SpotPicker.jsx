import './SpotPicker.css'

// 보관 위치를 한눈에 보고 고르는 카드 목록
export default function SpotPicker({ label, spots, value, onChange, disabled }) {
  return <fieldset className="spots" disabled={disabled}>
    <legend>{label}</legend>
    {spots.map(spot => <label key={spot.id} className="spot">
      <input type="radio" name="location" required value={spot.id}
        checked={value === undefined ? undefined : String(spot.id) === value}
        onChange={onChange && (() => onChange(String(spot.id)))} />
      <strong>{spot.code}</strong>
      {spot.details.map(text => <small key={text}>{text}</small>)}
      {spot.badge && <em>{spot.badge}</em>}
    </label>)}
    {!spots.length && <p>사용 가능한 위치가 없습니다.</p>}
  </fieldset>
}
