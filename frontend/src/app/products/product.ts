import { Category } from '../categories/category';

// A product as catalog's API returns it (ProductResponse). An interface only tells the compiler the JSON's shape:
// nothing checks the real answer at run time
export interface Product {
  id: number;
  name: string;
  description: string | null;
  price: number; // BigDecimal in Java, a plain number in JSON. Shown only: the services do all the money math
  stock: number;
  category: Category;
  createdAt: string; // an ISO-8601 instant, e.g. "2026-03-30T08:59:51.673868Z"
}
