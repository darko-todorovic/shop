import { apiRequests } from './keycloak';

// Which requests get the user's token: exactly the gateway's API
describe('apiRequests', () => {
  it.each([
    'http://localhost:8080/api',
    'http://localhost:8080/api/cart',
    'http://localhost:8080/api/orders?page=0',
  ])('includes %s', (url) => {
    expect(apiRequests.urlPattern.test(url)).toBe(true);
  });

  it.each([
    'http://localhost:8080/apix', // only the /api path itself, not a longer word
    'http://localhost:8180/realms/shop/protocol/openid-connect/token', // Keycloak
    'https://checkout.stripe.com/c/pay/cs_test_123', // any other site
    'http://localhost:8080/actuator/health', // the gateway, but not its API
  ])('leaves out %s', (url) => {
    expect(apiRequests.urlPattern.test(url)).toBe(false);
  });
});
