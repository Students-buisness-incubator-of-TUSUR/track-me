export const yandexLoginUrl = () => {
    // SSO backend injects the current BACKEND_URI via /client/config.js (main domain
    // for same-origin, api. for legacy); build-time value is only a fallback when that
    // runtime config is absent or empty.
    const runtimeGateway = typeof window !== "undefined" ? window._env_?.REACT_APP_CLIENT_GATEWAY_URI : "";
    const gateway = runtimeGateway || process.env.REACT_APP_CLIENT_GATEWAY_URI;
    if (gateway) return `${gateway.replace(/\/$/, "")}/oauth2/authorization/yandex`;
    const {hostname, protocol} = window.location;
    if (hostname.startsWith("sso.")) return `${protocol}//api.${hostname.slice(4)}/oauth2/authorization/yandex`;
    return "http://localhost:8081/oauth2/authorization/yandex";
};
