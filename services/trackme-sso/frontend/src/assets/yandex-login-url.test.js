import {yandexLoginUrl} from './yandex-login-url';

const originalLocation = window.location;

function setLocation(value) {
    Object.defineProperty(window, 'location', {value, writable: true, configurable: true});
}

afterEach(() => {
    setLocation(originalLocation);
    delete process.env.REACT_APP_CLIENT_GATEWAY_URI;
});

test('uses explicit gateway override', () => {
    process.env.REACT_APP_CLIENT_GATEWAY_URI = 'https://gateway.example/';
    expect(yandexLoginUrl()).toBe('https://gateway.example/oauth2/authorization/yandex');
});

test.each([
    ['https:', 'sso.trackme.startup-poligon.com', 'https://trackme.startup-poligon.com/oauth2/authorization/yandex'],
    ['https:', 'sso.trackme.test.startup-poligon.com', 'https://trackme.test.startup-poligon.com/oauth2/authorization/yandex'],
    ['http:', 'localhost', 'http://localhost:8081/oauth2/authorization/yandex'],
])('builds login URL for %s//%s without the legacy api subdomain', (protocol, hostname, expected) => {
    setLocation({protocol, hostname});
    expect(yandexLoginUrl()).toBe(expected);
});
