/** Body of every paged list endpoint (see the backend README, "Paging"). */
export interface PageResponse<T> {
  content: T[]
  /** Zero-based page index. */
  page: number
  size: number
  totalElements: number
  totalPages: number
}

/** Query parameters of a paged list. `sort` is `property,asc` or `property,desc`. */
export interface PageParams {
  page?: number
  size?: number
  sort?: string
}
