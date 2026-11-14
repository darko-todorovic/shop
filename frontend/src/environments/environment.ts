// Addresses outside the browser. One environment for now (local development); a production build would get its own
// file through "fileReplacements" in angular.json
export const environment = {
  // Every API call goes through the gateway. Its CORS settings allow this app's origin, http://localhost:4200
  // (config-repo/gateway-dev.properties)
  apiUrl: 'http://localhost:8080/api',
  // Where customers log in: Keycloak's realm "shop", as the public client shop-web (no secret: a browser app cannot
  // keep one). Its allowed redirect addresses include http://localhost:4200/* (docker/keycloak/shop-realm.json)
  keycloak: {
    url: 'http://localhost:8180',
    realm: 'shop',
    clientId: 'shop-web',
  },
};
