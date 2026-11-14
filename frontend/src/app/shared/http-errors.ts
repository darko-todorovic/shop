import { HttpErrorResponse } from '@angular/common/http';

// Whether a request failed with this HTTP status (404, 409, ...). Without an answer at all, the status is 0
export function hasStatus(error: unknown, status: number): boolean {
  return error instanceof HttpErrorResponse && error.status === status;
}

// The services answer errors as a ProblemDetail: {"status": 409, "detail": "What went wrong", ...}
export function problemDetail(error: unknown): string | undefined {
  return error instanceof HttpErrorResponse ? error.error?.detail : undefined;
}
