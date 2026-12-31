import { useEffect, useId, useRef } from 'react'

interface ConfirmDialogProps {
  open: boolean
  title: string
  message: string
  confirmLabel: string
  cancelLabel?: string
  busy?: boolean
  onConfirm: () => void
  onClose: () => void
}

export function ConfirmDialog({
  open,
  title,
  message,
  confirmLabel,
  cancelLabel = 'Keep it',
  busy = false,
  onConfirm,
  onClose,
}: ConfirmDialogProps) {
  const dialogRef = useRef<HTMLDialogElement>(null)
  const titleId = useId()

  useEffect(() => {
    const dialog = dialogRef.current
    if (!dialog) return

    if (open) {
      if (!dialog.open) {
        if (typeof dialog.showModal === 'function') {
          dialog.showModal()
        } else {
          dialog.setAttribute('open', '')
        }
      }
    } else if (dialog.open) {
      dialog.close()
    }
  }, [open])

  useEffect(() => {
    const dialog = dialogRef.current
    if (!dialog) return

    const handleClose = () => {
      const result = dialog.returnValue
      dialog.returnValue = ''
      if (result === 'confirm') {
        onConfirm()
      } else {
        onClose()
      }
    }

    dialog.addEventListener('close', handleClose)
    return () => dialog.removeEventListener('close', handleClose)
  }, [onConfirm, onClose])

  return (
    <dialog ref={dialogRef} className="confirm-dialog" aria-labelledby={titleId}>
      <h1 id={titleId} className="confirm-dialog-title">
        {title}
      </h1>
      <p className="confirm-dialog-message">{message}</p>
      <form method="dialog" className="confirm-dialog-actions">
        <button
          type="submit"
          value="cancel"
          className="btn btn-secondary"
          autoFocus
          disabled={busy}
        >
          {cancelLabel}
        </button>
        <button
          type="submit"
          value="confirm"
          className="btn btn-danger"
          disabled={busy}
        >
          {confirmLabel}
        </button>
      </form>
    </dialog>
  )
}
