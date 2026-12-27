import { useApp } from '../context/useApp'
import Icon from './Icons'

export default function Toast() {
  const { toasts } = useApp()
  if (!toasts.length) return null

  return (
    <div className="toast-container">
      {toasts.map(t => (
        <div key={t.id} className={`toast glass toast-${t.type}`}>
          <Icon name={t.type === 'error' ? 'alert' : t.type === 'success' ? 'check' : 'info'} size={18} />
          <span>{t.message}</span>
        </div>
      ))}
    </div>
  )
}
