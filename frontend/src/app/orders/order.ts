import { CartItem } from '../cart/cart';

// order-service's OrderStatus. NEW (a checkout still in progress) never reaches the customer's pages
export type OrderStatus = 'NEW' | 'PENDING_PAYMENT' | 'PAID' | 'CANCELLED';

// One order with its lines (OrderResponse). checkoutUrl: Stripe's payment page, only while the order waits for its
// payment
export interface Order {
  id: number;
  status: OrderStatus;
  total: number;
  createdAt: string;
  items: OrderItem[];
  checkoutUrl: string | null;
}

// An order line: the product's name and price from the moment of purchase, in the same shape as a cart line
export type OrderItem = CartItem;

// One order in the "my orders" list, without its lines (OrderSummaryResponse)
export interface OrderSummary {
  id: number;
  status: OrderStatus;
  total: number;
  createdAt: string;
}

// The words the customer sees for a status
export function statusLabel(status: OrderStatus): string {
  switch (status) {
    case 'NEW':
      return 'Being placed';
    case 'PENDING_PAYMENT':
      return 'Waiting for payment';
    case 'PAID':
      return 'Paid';
    case 'CANCELLED':
      return 'Cancelled';
  }
}
