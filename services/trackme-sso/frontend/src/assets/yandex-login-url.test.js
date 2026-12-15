import {yandexLoginUrl} from './yandex-login-url';

const originalLocation = window.location;

function setLocation(value) {
    Object.defineProperty(window, 'location', {value, writable: true, configurable: true});
}

afterEach(() => {
    setLocation(originalLocation);
    delete process.env.REACT_APP_CLIENT_GATEWAY_URI;
    delete window._env_;
});

test('uses runtime gateway config injected by SSO backend', () => {
    setLocation({protocol: 'https:', hostname: 'sso.trackme.test.startup-poligon.com'});
    window._env_ = {REACT_APP_CLIENT_GATEWAY_URI: 'https://trackme.test.startup-poligon.com/'};
    expect(yandexLoginUrl()).toBe('https://trackme.test.startup-poligon.com/oauth2/authorization/yandex');
});

test('prefers runtime gateway config over build-time override', () => {
    process.env.REACT_APP_CLIENT_GATEWAY_URI = 'https://build.example/';
    window._env_ = {REACT_APP_CLIENT_GATEWAY_URI: 'https://trackme.example'};
    expect(yandexLoginUrl()).toBe('https://trackme.example/oauth2/authorization/yandex');
});

test('uses explicit build-time gateway override when runtime config is empty', () => {
    process.env.REACT_APP_CLIENT_GATEWAY_URI = 'https://gateway.example/';
    window._env_ = {REACT_APP_CLIENT_GATEWAY_URI: ''};
    expect(yandexLoginUrl()).toBe('https://gateway.example/oauth2/authorization/yandex');
});

test.each([
    ['https:', 'sso.trackme.startup-poligon.com', 'https://api.trackme.startup-poligon.com/oauth2/authorization/yandex'],
    ['https:', 'sso.trackme.test.startup-poligon.com', 'https://api.trackme.test.startup-poligon.com/oauth2/authorization/yandex'],
    ['http:', 'localhost', 'http://localhost:8081/oauth2/authorization/yandex'],
])('falls back to the legacy api gateway for %s//%s when runtime config is unavailable', (protocol, hostname, expected) => {
    setLocation({protocol, hostname});
    expect(yandexLoginUrl()).toBe(expected);
});
