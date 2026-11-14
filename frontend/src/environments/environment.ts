// Addresses outside the browser. One environment for now (local development); a production build would get its own
// file through "fileReplacements" in angular.json
export const environment = {
  // Every API call goes through the gateway. Its CORS settings allow this app's origin, http://localhost:4200
  // (config-repo/gateway-dev.properties)
  apiUrl: 'http://localhost:8080/api',
};
