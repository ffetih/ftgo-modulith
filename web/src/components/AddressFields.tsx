import { useId } from 'react'
import type { Address } from '../types'

interface AddressFieldsProps {
  legend: string
  value: Address
  onChange: (next: Address) => void
  disabled?: boolean
}

export function AddressFields({ legend, value, onChange, disabled = false }: AddressFieldsProps) {
  const baseId = useId()

  const update = (field: keyof Address, nextValue: string) => {
    onChange({
      ...value,
      [field]: nextValue,
    })
  }

  return (
    <fieldset className="address-fieldset" disabled={disabled}>
      <legend>{legend}</legend>

      <div className="field">
        <label htmlFor={`${baseId}-street1`}>
          Street address <span aria-hidden="true">*</span>
        </label>
        <input
          id={`${baseId}-street1`}
          name="street1"
          type="text"
          autoComplete="address-line1"
          enterKeyHint="next"
          required
          value={value.street1}
          onChange={(e) => update('street1', e.target.value)}
        />
      </div>

      <div className="field">
        <label htmlFor={`${baseId}-street2`}>Apartment, suite, or floor (optional)</label>
        <input
          id={`${baseId}-street2`}
          name="street2"
          type="text"
          autoComplete="address-line2"
          enterKeyHint="next"
          value={value.street2 ?? ''}
          onChange={(e) => update('street2', e.target.value)}
        />
      </div>

      <div className="field-row">
        <div className="field">
          <label htmlFor={`${baseId}-city`}>
            City <span aria-hidden="true">*</span>
          </label>
          <input
            id={`${baseId}-city`}
            name="city"
            type="text"
            autoComplete="address-level2"
            enterKeyHint="next"
            required
            value={value.city}
            onChange={(e) => update('city', e.target.value)}
          />
        </div>

        <div className="field field-narrow">
          <label htmlFor={`${baseId}-state`}>State (optional)</label>
          <input
            id={`${baseId}-state`}
            name="state"
            type="text"
            autoComplete="address-level1"
            enterKeyHint="next"
            value={value.state ?? ''}
            onChange={(e) => update('state', e.target.value)}
          />
        </div>

        <div className="field field-narrow">
          <label htmlFor={`${baseId}-zip`}>
            ZIP code <span aria-hidden="true">*</span>
          </label>
          <input
            id={`${baseId}-zip`}
            name="zip"
            type="text"
            inputMode="numeric"
            autoComplete="postal-code"
            enterKeyHint="next"
            required
            value={value.zip}
            onChange={(e) => update('zip', e.target.value)}
          />
        </div>
      </div>
    </fieldset>
  )
}

export function cleanAddress(address: Address): Address {
  return {
    street1: address.street1.trim(),
    street2: address.street2?.trim() ? address.street2.trim() : null,
    city: address.city.trim(),
    state: address.state?.trim() ? address.state.trim() : null,
    zip: address.zip.trim(),
  }
}

export const EMPTY_ADDRESS: Address = {
  street1: '',
  street2: '',
  city: '',
  state: '',
  zip: '',
}
