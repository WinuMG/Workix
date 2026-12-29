import { isAxiosError, type AxiosResponse } from 'axios'

/** One entry of the `errors` list in a 400 VALIDATION_FAILED response. */
export interface FieldError {
  field: string | null
  message: string
}

/** RFC 9457 Problem Details, as returned by every backend error (see the backend README). */
export interface ProblemDetail {
  type?: string
  title?: string
  status?: number
  detail?: string
  instance?: string
  code?: string
  errors?: FieldError[]
}

export const NETWORK_ERROR = 'NETWORK_ERROR'
export const UNKNOWN_ERROR = 'UNKNOWN_ERROR'

/**
 * Every failed API call rejects with an ApiError. `message` is safe to show to the user; `code` is the
 * backend's stable error code (for example `STALE_VERSION`) for code that needs to react to a specific case.
 */
export class ApiError extends Error {
  readonly status: number
  readonly code: string
  readonly fieldErrors: FieldError[]

  constructor(status: number, code: string, message: string, fieldErrors: FieldError[] = []) {
    super(message)
    this.name = 'ApiError'
    this.status = status
    this.code = code
    this.fieldErrors = fieldErrors
  }
}

function isProblemDetail(data: unknown): data is ProblemDetail {
  return typeof data === 'object' && data !== null && ('code' in data || 'detail' in data)
}

/** The number of the request, for unexpected errors: with it, whoever runs Workix finds the cause in the log. */
function reference(response: AxiosResponse): string {
  const id: unknown = response.headers['x-request-id']
  return response.status >= 500 && id ? ` Number for your administrator: ${id}` : ''
}

export function toApiError(error: unknown): ApiError {
  if (error instanceof ApiError) {
    return error
  }
  if (isAxiosError(error)) {
    const response = error.response
    if (!response) {
      return new ApiError(
        0,
        NETWORK_ERROR,
        'Cannot reach the server. Check your connection and try again.',
      )
    }
    if (isProblemDetail(response.data)) {
      const problem = response.data
      return new ApiError(
        response.status,
        problem.code ?? UNKNOWN_ERROR,
        (problem.detail ?? problem.title ?? 'Something went wrong.') + reference(response),
        problem.errors ?? [],
      )
    }
    return new ApiError(
      response.status,
      UNKNOWN_ERROR,
      `The server answered with an unexpected error (${response.status}).${reference(response)}`,
    )
  }
  return new ApiError(0, UNKNOWN_ERROR, 'Something went wrong. Please try again.')
}
