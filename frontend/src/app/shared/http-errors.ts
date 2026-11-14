import { HttpErrorResponse } from '@angular/common/http';

// Whether a request failed with this HTTP status (404, 409, ...). Without an answer at all, the status is 0
export function hasStatus(error: unknown, status: number): boolean {
  return error instanceof HttpErrorResponse && error.status === status;
}

// The services answer errors as a ProblemDetail: {"status": 409, "detail": "What went wrong", ...}
export function problemDetail(error: unknown): string | undefined {
  return error instanceof HttpErrorResponse ? error.error?.detail : undefined;
}

// A 400 from catalog lists the fields it refused: "errors": [{"field": "price", "message": "must be ..."}]
export function invalidFields(error: unknown): string[] {
  if (!(error instanceof HttpErrorResponse) || !Array.isArray(error.error?.errors)) {
    return [];
  }
  return error.error.errors.map((e: { field: string; message: string }) => `${e.field} ${e.message}`);
}
