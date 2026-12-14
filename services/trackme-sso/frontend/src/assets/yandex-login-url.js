export const yandexLoginUrl = () => {
    const gateway = process.env.REACT_APP_CLIENT_GATEWAY_URI;
    if (gateway) return `${gateway.replace(/\/$/, "")}/oauth2/authorization/yandex`;
    const {hostname, protocol} = window.location;
    if (hostname.startsWith("sso.")) return `${protocol}//api.${hostname.slice(4)}/oauth2/authorization/yandex`;
    return "http://localhost:8081/oauth2/authorization/yandex";
};
