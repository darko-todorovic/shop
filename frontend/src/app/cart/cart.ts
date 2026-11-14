// The customer's cart as cart-service returns it (CartResponse). Names and prices are catalog's current ones
export interface Cart {
  customerId: string;
  items: CartItem[];
  total: number;
}

// One line of the cart (CartItemResponse); an order line has the same shape
export interface CartItem {
  productId: number;
  name: string;
  unitPrice: number;
  quantity: number;
  lineTotal: number;
}
