// Yeni şifre + tekrarı. İkisi aynı değilse tarayıcı formu göndermez (setCustomValidity).
type Props = {
  password: string
  repeat: string
  onPasswordChange: (value: string) => void
  onRepeatChange: (value: string) => void
}

export default function NewPasswordFields({ password, repeat, onPasswordChange, onRepeatChange }: Props) {
  return (
    <>
      <div className="form-field">
        <label htmlFor="newPassword" className="form-label">Yeni şifre</label>
        <input id="newPassword" type="password" className="form-control" autoComplete="new-password" required
          minLength={12} maxLength={72} value={password} onChange={(e) => onPasswordChange(e.target.value)}
          aria-describedby="newPasswordHelp" />
        <div id="newPasswordHelp" className="mt-1 text-sm text-muted">
          En az 12 karakter; kullanıcı adınızı içermemeli. Birkaç kelimelik bir cümle kolay hatırlanır.
        </div>
      </div>
      <div className="form-field">
        <label htmlFor="repeatPassword" className="form-label">Yeni şifre (tekrar)</label>
        <input id="repeatPassword" type="password" className="form-control" autoComplete="new-password" required
          ref={(input) => input?.setCustomValidity(repeat === password ? '' : 'Şifreler aynı değil')}
          value={repeat} onChange={(e) => onRepeatChange(e.target.value)} />
      </div>
    </>
  )
}
