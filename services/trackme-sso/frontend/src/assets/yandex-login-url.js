export const yandexLoginUrl = () => {
    // SSO backend injects its current BACKEND_URI via /client/config.js, so old-frontend
    // compatibility mode (api.) and same-origin mode (main domain) both get a matching button.
    const runtimeGateway = typeof window !== "undefined" ? window._env_?.REACT_APP_CLIENT_GATEWAY_URI : "";
    const gateway = runtimeGateway || process.env.REACT_APP_CLIENT_GATEWAY_URI;
    if (gateway) return `${gateway.replace(/\/$/, "")}/oauth2/authorization/yandex`;
    const {hostname, protocol} = window.location;
    if (hostname.startsWith("sso.")) return `${protocol}//${hostname.slice(4)}/oauth2/authorization/yandex`;
    return "http://localhost:8081/oauth2/authorization/yandex";
};
