import { ROLE_LABELS } from '../../auth/roleLabels.js'

export default function RoleFields({ roles = [], disabled }) {
  return (
    <fieldset className="account-roles" disabled={disabled}>
      <legend>담당 역할 · 복수 선택 가능</legend>
      {Object.entries(ROLE_LABELS).map(([code, label]) => (
        <label key={code}>
          <input type="checkbox" name="roleCodes" value={code} defaultChecked={roles.includes(code)} />
          {label}
        </label>
      ))}
    </fieldset>
  )
}
