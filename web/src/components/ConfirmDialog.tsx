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
  const handledCloseRef = useRef(false)
  const titleId = useId()
  const messageId = useId()

  useEffect(() => {
    const dialog = dialogRef.current
    if (!dialog) return

    if (open) {
      handledCloseRef.current = false
      if (!dialog.open) {
        if (typeof dialog.showModal === 'function') {
          dialog.showModal()
        } else {
          dialog.setAttribute('open', '')
        }
      }
    } else if (dialog.open) {
      handledCloseRef.current = true
      if (typeof dialog.close === 'function') {
        dialog.close()
      } else {
        dialog.removeAttribute('open')
      }
    }
  }, [open])

  useEffect(() => {
    const dialog = dialogRef.current
    if (!dialog) return

    const handleClose = () => {
      if (handledCloseRef.current) {
        handledCloseRef.current = false
        return
      }
      onClose()
    }

    dialog.addEventListener('close', handleClose)
    return () => dialog.removeEventListener('close', handleClose)
  }, [onClose])

  const closeWith = (value: 'cancel' | 'confirm') => {
    handledCloseRef.current = true
    const dialog = dialogRef.current
    if (dialog?.open) {
      if (typeof dialog.close === 'function') {
        dialog.close()
      } else {
        dialog.removeAttribute('open')
      }
    }
    if (value === 'confirm') {
      onConfirm()
    } else {
      onClose()
    }
  }

  return (
    <dialog ref={dialogRef} className="confirm-dialog" aria-labelledby={titleId} aria-describedby={messageId}>
      <h1 id={titleId} className="confirm-dialog-title">
        {title}
      </h1>
      <p id={messageId} className="confirm-dialog-message">{message}</p>
      <form
        method="dialog"
        className="confirm-dialog-actions"
        onSubmit={(event) => {
          event.preventDefault()
        }}
      >
        <button
          type="button"
          className="btn btn-secondary"
          autoFocus
          disabled={busy}
          onClick={() => closeWith('cancel')}
        >
          {cancelLabel}
        </button>
        <button
          type="button"
          className="btn btn-danger"
          disabled={busy}
          onClick={() => closeWith('confirm')}
        >
          {confirmLabel}
        </button>
      </form>
    </dialog>
  )
}
