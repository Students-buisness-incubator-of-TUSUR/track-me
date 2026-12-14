export const PASSWORD_SPECIAL_CHARACTERS = '@$!%*?&';
export const REGISTRATION_PASSWORD_SPECIAL_CHARACTERS = `${PASSWORD_SPECIAL_CHARACTERS}_`;

// Registration, reset and their hints must use the same rules.
export const passwordRequirements = (password = '', specialCharacters = PASSWORD_SPECIAL_CHARACTERS) => [
    { id: 'length', valid: password.length >= 6, hint: 'От 6 символов', error: 'длина пароля должна быть не менее 6 символов' },
    { id: 'upper', valid: /[A-Z]/.test(password), hint: 'Заглавная латинская буква', error: 'пароль должен содержать заглавную латинскую букву' },
    { id: 'lower', valid: /[a-z]/.test(password), hint: 'Строчная латинская буква', error: 'пароль должен содержать строчную латинскую букву' },
    { id: 'digit', valid: /[0-9]/.test(password), hint: 'Хотя бы одна цифра', error: 'пароль должен содержать цифру' },
    { id: 'special', valid: [...password].some(character => specialCharacters.includes(character)), hint: `Спецсимвол (${specialCharacters})`, error: `пароль должен содержать специальный символ (${specialCharacters})` },
    { id: 'characters', valid: password.length > 0 && [...password].every(character => /[A-Za-z0-9]/.test(character) || specialCharacters.includes(character)), hint: `Только латинские буквы, цифры и ${specialCharacters}; без пробелов`, error: `недопустимый символ: разрешены только латинские буквы A–Z, a–z, цифры 0–9 и ${specialCharacters}; без пробелов` },
];

export const passwordChecks = (password = '', specialCharacters = PASSWORD_SPECIAL_CHARACTERS) => passwordRequirements(password, specialCharacters)
    .filter(requirement => !requirement.valid)
    .map(requirement => `• ${requirement.error}\n`).join('');

export const passwordsMatch = (password, confirmPassword) =>
    confirmPassword && password !== confirmPassword
        ? "\u{2022} пароли не совпадают"
        : "";
