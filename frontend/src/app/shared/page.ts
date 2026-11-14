// One page of a list, in the JSON shape of Spring Data's PagedModel (catalog's products, later order's orders):
// {"content": [...], "page": {"size": 20, "number": 0, "totalElements": 62, "totalPages": 4}}
export interface Page<T> {
  content: T[];
  page: {
    size: number;
    number: number; // counts from 0
    totalElements: number;
    totalPages: number;
  };
}
