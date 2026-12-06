import React from 'react';
import { render, screen, fireEvent } from '@testing-library/react';
import '@testing-library/jest-dom';
import Register from './Register';
import LoginAPI from '../../services/login-service';

// Мокаем API сервис, чтобы не дергать реальный бэкенд
jest.mock('../../services/login-service', () => ({
  availableOrganizations: jest.fn(),
  register: jest.fn(() => Promise.resolve({ status: 200 }))
}));

beforeEach(() => {
  jest.clearAllMocks();
  LoginAPI.availableOrganizations.mockImplementation(() => new Promise(() => {}));
});

async function selectOrganization() {
  expect(await screen.findByRole('option', { name: 'Тестовый университет' })).toBeInTheDocument();
  fireEvent.change(screen.getByLabelText('Организация'), { target: { value: 'org-university' } });
}

const organizationResponse = { data: [{ id: 'org-university', name: 'Тестовый университет' }] };

describe('Register Component', () => {
  const renderWithRouter = (ui) => render(ui);

  test('renders registration form correctly', () => {
    renderWithRouter(<Register />);
    expect(screen.getByText(/Регистрация/i)).toBeInTheDocument();
    expect(screen.getByLabelText(/Имя пользователя в Telegram/i)).toBeInTheDocument();
  });

  test('shows error message for short username', () => {
    renderWithRouter(<Register />);
    const usernameInput = screen.getByLabelText(/Имя пользователя в Telegram/i);
    
    // Вводим короткое имя
    fireEvent.change(usernameInput, { target: { value: 'abc' } });
    
    // Проверяем, что появилось сообщение об ошибке (оно выводится через usernameChecks)
    expect(screen.getByText(/имя пользователя должно быть не менее 6 символов/i)).toBeInTheDocument();
  });

  test('rejects submission if password validation fails', () => {
    renderWithRouter(<Register />);
    const passwordInput = screen.getByLabelText(/Пароль/i);

    // Вводим простой пароль (не проходит по сложности)
    fireEvent.change(passwordInput, { target: { value: '123' } });
    
    fireEvent.change(screen.getByLabelText(/Имя пользователя в Telegram/i), { target: { value: 'valid_user' } });
    fireEvent.submit(screen.getByRole('form', { name: 'Регистрация' }));
    expect(screen.getByText(/Пароль не удовлетворяет требованиям/i)).toBeInTheDocument();
  });
});

test('explains disallowed password characters instead of showing an all-green checklist', async () => {
  LoginAPI.availableOrganizations.mockResolvedValue(organizationResponse);
  render(<Register />);
  await selectOrganization();
  fireEvent.change(screen.getByLabelText(/Имя пользователя в Telegram/i), { target: { value: 'valid_user' } });
  fireEvent.change(screen.getByLabelText('Пароль'), { target: { value: 'Abc12@-' } });
  expect(screen.getByText(/недопустимый символ: разрешены только латинские буквы/)).not.toHaveClass('is-valid');
  expect(screen.getByRole('button', { name: 'Зарегистрироваться' })).toBeDisabled();
  fireEvent.change(screen.getByLabelText('Пароль'), { target: { value: 'Abc12@' } });
  expect(screen.getByText('Только латинские буквы, цифры и @$!%*?&_; без пробелов')).toHaveClass('is-valid');
  expect(screen.getByRole('button', { name: 'Зарегистрироваться' })).toBeEnabled();
});
test('preserves literal plus and percent characters from OAuth registration parameters', () => {
  const originalUrl = window.location.pathname + window.location.search;
  window.history.replaceState({}, '', '/client/registration?email=user%2Btag%40example.org&name=Test%20%2B%20100%25');
  try {
    render(<Register />);
    expect(screen.getByDisplayValue('user+tag@example.org')).toBeInTheDocument();
    expect(screen.getByDisplayValue('Test + 100%')).toBeInTheDocument();
  } finally {
    window.history.replaceState({}, '', originalUrl);
  }
});

test('requires both consents before submitting registration', async () => {
  LoginAPI.availableOrganizations.mockResolvedValue(organizationResponse);
  LoginAPI.register.mockImplementation(() => new Promise(() => {}));
  render(<Register />);
  await selectOrganization();

  fireEvent.change(screen.getByLabelText('Имя пользователя в Telegram (без @)'), {
    target: { value: 'tester123' },
  });
  fireEvent.change(screen.getByLabelText('Пароль'), {
    target: { value: 'Abc123_' },
  });
  fireEvent.change(screen.getByLabelText('ФИО'), {
    target: { value: 'Иван Иванов' },
  });
  fireEvent.change(screen.getByLabelText('Email'), {
    target: { value: 'example@email.ru' },
  });
  fireEvent.change(screen.getByLabelText('Номер телефона'), {
    target: { value: '+79001234567' },
  });
  fireEvent.click(screen.getByRole('button', { name: 'Зарегистрироваться' }));

  const policy = screen.getByRole('checkbox', {
    name: 'Я ознакомился с политикой в отношении обработки данных.',
  });
  const personalData = screen.getByRole('checkbox', {
    name: 'Я даю согласие на обработку персональных данных.',
  });
  const accept = screen.getByRole('button', { name: 'Принимаю' });

  expect(accept).toBeDisabled();
  fireEvent.click(policy);
  expect(accept).toBeDisabled();
  expect(LoginAPI.register).not.toHaveBeenCalled();
  fireEvent.click(personalData);
  expect(accept).toBeEnabled();
  fireEvent.click(accept);

  expect(LoginAPI.register).toHaveBeenCalledWith(expect.objectContaining({
    username: 'tester123',
    password: 'Abc123_',
    email: 'example@email.ru',
    organizationId: 'org-university',
  }));
});

test('requires an explicit organization choice even when only one is available', async () => {
  LoginAPI.availableOrganizations.mockResolvedValue(organizationResponse);
  render(<Register />);
  expect(screen.getByText('Загрузка организаций…')).toBeInTheDocument();
  expect(screen.getByLabelText('Организация')).toBeDisabled();
  expect(await screen.findByRole('option', { name: 'Тестовый университет' })).toBeInTheDocument();
  expect(screen.getByLabelText('Организация')).toHaveValue('');
  fireEvent.change(screen.getByLabelText('Имя пользователя в Telegram (без @)'), { target: { value: 'tester123' } });
  fireEvent.change(screen.getByLabelText('Пароль'), { target: { value: 'Abc123@' } });
  expect(screen.getByRole('button', { name: 'Зарегистрироваться' })).toBeDisabled();
  fireEvent.submit(screen.getByRole('form', { name: 'Регистрация' }));
  expect(screen.getByText('Выберите доступную организацию для регистрации')).toBeInTheDocument();
  expect(screen.queryByRole('button', { name: 'Принимаю' })).not.toBeInTheDocument();
  expect(LoginAPI.register).not.toHaveBeenCalled();
  await selectOrganization();
  expect(screen.getByRole('button', { name: 'Зарегистрироваться' })).toBeEnabled();
});

test('shows an organization error and retries without losing form values', async () => {
  LoginAPI.availableOrganizations.mockRejectedValueOnce(new Error('offline')).mockResolvedValueOnce(organizationResponse);
  render(<Register />);
  fireEvent.change(screen.getByLabelText('Email'), { target: { value: 'retained@example.org' } });
  expect(await screen.findByText('Не удалось загрузить организации. Попробуйте снова.')).toBeInTheDocument();
  fireEvent.click(screen.getByRole('button', { name: 'Повторить загрузку' }));
  await selectOrganization();
  expect(LoginAPI.availableOrganizations).toHaveBeenCalledTimes(2);
  expect(screen.getByLabelText('Email')).toHaveValue('retained@example.org');
  expect(screen.queryByText('Не удалось загрузить организации. Попробуйте снова.')).not.toBeInTheDocument();
});

test('does not silently use a default organization for an empty catalog', async () => {
  LoginAPI.availableOrganizations.mockResolvedValue({ data: [] });
  render(<Register />);
  expect(await screen.findByText('Нет организаций, доступных для регистрации.')).toBeInTheDocument();
  expect(screen.getByLabelText('Организация')).toBeDisabled();
  expect(screen.getByRole('button', { name: 'Зарегистрироваться' })).toBeDisabled();
  expect(LoginAPI.register).not.toHaveBeenCalled();
});

test('treats a malformed organization response as an error, not an empty catalog', async () => {
  LoginAPI.availableOrganizations.mockResolvedValue({ data: { content: [] } });
  render(<Register />);
  expect(await screen.findByText('Не удалось загрузить организации. Попробуйте снова.')).toBeInTheDocument();
  expect(screen.queryByText('Нет организаций, доступных для регистрации.')).not.toBeInTheDocument();
});
