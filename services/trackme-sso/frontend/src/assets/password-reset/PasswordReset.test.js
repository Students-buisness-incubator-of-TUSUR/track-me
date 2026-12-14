import { fireEvent, render, screen } from '@testing-library/react';
import PasswordReset from './PasswordReset';

jest.mock('react-router-dom', () => ({ useLocation: () => ({ search: '?token=test-token' }) }), { virtual: true });
jest.mock('../../services/login-service', () => ({ resetPassword: jest.fn() }));

test('explains underscores accurately without restricting the message to Latin letters', () => {
    render(<PasswordReset />);
    fireEvent.change(screen.getByLabelText('Новый пароль'), { target: { value: 'Abc12@_' } });
    expect(screen.getByText(/недопустимый символ: разрешены только латинские буквы/)).toHaveTextContent('цифры 0–9 и @$!%*?&; без пробелов');
    expect(screen.queryByText(/только латинские символы/)).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: 'Сохранить пароль' })).toBeDisabled();
});
