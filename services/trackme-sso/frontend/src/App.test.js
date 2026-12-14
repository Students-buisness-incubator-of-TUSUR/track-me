import {render, screen, waitFor} from '@testing-library/react';
import App from './App';

test.each([
    ['/client/login', 'Вход в TrackMe'],
    ['/client/recovery', 'Восстановление пароля'],
    ['/client/reset?token=test-token', 'Придумайте новый пароль'],
])('opens the actual SSO screen at %s', async (path, heading) => {
    const originalFetch = global.fetch;
    global.fetch = jest.fn().mockResolvedValue({json: async () => ({token: 'csrf-token', parameterName: '_csrf'})});
    window.history.replaceState({}, '', `${process.env.REACT_APP_BASE_PATH || ''}${path}`);
    try {
        render(<App/>);
        expect(screen.getByRole('heading', {name: heading})).toBeInTheDocument();
        if (path === '/client/login') {
            await waitFor(() => expect(document.querySelector('input[name="_csrf"]')).toHaveValue('csrf-token'));
            expect(screen.getByRole('button', {name: 'Войти'})).toHaveAttribute('type', 'submit');
        }
    } finally {
        global.fetch = originalFetch;
        window.history.replaceState({}, '', '/');
    }
});
