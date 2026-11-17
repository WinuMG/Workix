import type { FormInstance } from 'antd'
import { toApiError } from './errors'

/**
 * Shows the backend's validation errors (400 `VALIDATION_FAILED`) next to the form fields they belong to.
 * Field names use dots for nested values (`settings.priorityWeights.safety`); `prefix` drops the request's
 * outer object so they match the form's field names.
 *
 * @returns the message to show above the form, for errors that belong to no field (or every other error)
 */
export function applyFieldErrors(
  form: FormInstance,
  error: unknown,
  prefix?: string,
): string | null {
  const apiError = toApiError(error)
  const known = new Set(form.getFieldsError().map(({ name }) => name.join('.')))
  const unmatched: string[] = []
  const fields = new Map<string, string[]>()
  for (const { field, message } of apiError.fieldErrors) {
    const name =
      field && prefix && field.startsWith(prefix + '.') ? field.slice(prefix.length + 1) : field
    if (name && known.has(name)) {
      fields.set(name, [...(fields.get(name) ?? []), message])
    } else {
      unmatched.push(name ? `${name}: ${message}` : message)
    }
  }
  form.setFields(
    [...fields].map(([name, errors]) => ({
      name: name.split('.'),
      errors: errors.map(capitalize),
    })),
  )
  if (apiError.fieldErrors.length === 0) {
    return apiError.message
  }
  return unmatched.length > 0 ? unmatched.map(capitalize).join(' ') : null
}

function capitalize(message: string): string {
  return message.charAt(0).toUpperCase() + message.slice(1)
}
