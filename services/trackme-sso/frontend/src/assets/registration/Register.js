import React, { useState, useEffect } from "react";
import "./Register.css";
import LoginAPI from "../../services/login-service";
import InputBox from "../input-box/InputBox";
import AuthLayout from "../AuthLayout";
import {yandexLoginUrl} from "../yandex-login-url";
import { passwordChecks as validatePassword, passwordRequirements, REGISTRATION_PASSWORD_SPECIAL_CHARACTERS } from '../../utils/password-validation';
const Register = () => {
    const basePath = process.env.REACT_APP_BASE_PATH || "";
    const [username, _setUsername] = useState("");
    const [password, setPassword] = useState("");
    const [fullName, setFullName] = useState("");
    const [email, setEmail] = useState("");
    const [phoneNumber, setPhoneNumber] = useState("");
    const [role, setRole] = useState("TRACKER");
    const [organizationId, setOrganizationId] = useState("");
    const [organizations, setOrganizations] = useState([]);
    const [organizationsLoading, setOrganizationsLoading] = useState(true);
    const [organizationsError, setOrganizationsError] = useState("");
    const [organizationAttempt, setOrganizationAttempt] = useState(0);
    const [errorMessage, setErrorMessage] = useState("");
    const [showModal, setShowModal] = useState(false);
    const [acceptedPolicy, setAcceptedPolicy] = useState(false);
    const [acceptedPersonalData, setAcceptedPersonalData] = useState(false);
    const termsText = `1. ОБЩИЕ ПОЛОЖЕНИЯ
1.1. Настоящее пользовательское соглашение (далее – Соглашение) относится к использованию веб-сервиса TrackMe (далее – Сервис) и заключается между федеральным государственным автономным образовательным учреждением высшего образования «Томский государственный университет систем управления и радиоэлектроники» (далее – ТУСУР, ИНН 7021000043, ОГРН 1027000867068, зарегистрирован по адресу: 634050, г. Томск, пр. Ленина, д. 40), являющимся правообладателем Сервиса с одной стороны, и физическим лицом (далее – Пользователь), использующим данный сервис с другой стороны.
1.2 Соглашение является публичной офертой. Используя Сервис, в том числе, путем просмотра страниц и материалов, Пользователь подтверждает, что ознакомлен и согласен с Правовой информацией Сервиса и настоящим Соглашением и безоговорочно принимает все условия Соглашения.
2. ПРЕДМЕТ СОГЛАШЕНИЯ
2.1 Предметом Соглашения является предоставление Пользователю доступа к Сервису, согласно выбранной им и подтверждённой администрацией Сервиса роли (трекер или администратор).
2.2 Под действие Соглашения подпадают все существующие (реально функционирующие) на данный момент услуги Сервиса, а также любые их последующие модификации и появляющиеся в дальнейшем дополнительные услуги.
3. ПРИНИМАЯ СОГЛАШЕНИЕ
3.1 Пользователь подтверждает, что достиг возраста совершеннолетия по законодательству Российской Федерации.
3.2 Пользователь обязуется использовать Сервис в соответствии с действующими и применимыми в данной области законами Российской Федерации.
3.3 Пользователь соглашается, что не имеет права модифицировать, продавать, распространять любые материалы, размещённые на Сервисе (в том числе созданные самим пользователем) целиком или по частям.
3.4 Пользователь уведомляется, что Сервис является объектом авторского права и защищается законодательством РФ. Все материалы, созданные на Сервисе в рамках работы Пользователя, не могут стать принадлежащим ему объектом авторского права и могут свободно использоваться администрацией Сервиса в рамках действующего законодательства Российской Федерации.
3.5 Пользователь осознаёт, что при использовании Сервиса запрещена загрузка, передача, изменение или размещение информации, данных или изображений, которые нарушают исключительные права третьих лиц, в частности авторские и смежные с ними права, а также исключительные права на изобретение, полезную модель, промышленный образец или товарный знак.
3.6 Пользователь даёт согласие ТУСУРу на обработку своих персональных данных в целях организации работы Сервиса, то есть на совершение действий, предусмотренных п. 3 ст. 3 Федерального закона от 27.07.2006 № 152-ФЗ «О персональных данных». Перечень персональных данных, на обработку которых дается согласие:
- фамилия, имя, отчество;
- адрес электронной почты;
- ник-нейм в мессенджере Telegram;
- номер телефона;
- результаты работы в рамках Сервиса;
- фотографии.
4. ЗАКЛЮЧИТЕЛЬНЫЕ ПОЛОЖЕНИЯ
4.1 ТУСУР имеет право в любой момент вносить изменение в Соглашение в одностороннем порядке без какого-либо специального уведомления. Новая редакция Соглашения вступает в силу с момента ее размещения на Сервисе.
4.2 ТУСУР оставляет за собой право незамедлительно без предварительного предупреждения ограничить или блокировать доступ к Сервису или принимать иные меры в отношении Пользователя, нарушившего условия настоящего Соглашения. Кроме того, в случае нарушения Пользователем Соглашения, ТУСУР обязуется активно содействовать представителям органов охраны правопорядка в сборе и предоставлении информации о Пользователе, нарушившем настоящее Соглашение, а также законодательство Российской Федерации.
4.3 Давая согласие Пользователь подтверждает своё безоговорочное согласие со всеми пунктами Соглашения, а также своё соответствие всем условиям, отражённым в формах регистрации и необходимыми для успешной регистрации.
4.4. ТУСУР вправе в одностороннем порядке отказаться от настоящего Соглашения и прекратить предоставление услуг по использованию Сервиса.
4.5 Все споры между ТУСУРом и Пользователем разрешаются путём переговоров, а в случае невозможности мирного урегулирования – в соответствии с законодательством Российской Федерации.
4.6 Все отношения сторон по настоящему Соглашению регулируются законодательством Российской Федерации.`;

    const setUsername = (newUsername) => {
        _setUsername(newUsername.replace("@", ""));
    }

    const usernameChecks = () => {
        const usernameMin = 6;
        if (username.length === 0) return "";
        return ""
            + ((username.length < usernameMin) ? `• имя пользователя должно быть не менее ${usernameMin} символов\n` : "")
            + (/[^A-Za-z0-9_.-]/.test(username) ? "• имя пользователя должно содержать только латинские буквы, цифры, _, ., -\n" : "");
    }

    const passwordChecks = () => validatePassword(password, REGISTRATION_PASSWORD_SPECIAL_CHARACTERS);

    useEffect(() => {
        let active = true;
        setOrganizationsLoading(true);
        setOrganizationsError("");
        setOrganizationId("");
        LoginAPI.availableOrganizations().then(response => {
            if (!Array.isArray(response.data) || response.data.some(item =>
                !item || typeof item.id !== 'string' || !item.id || typeof item.name !== 'string' || !item.name.trim())) {
                throw new Error('Invalid organizations response');
            }
            if (active) setOrganizations(response.data);
        }).catch(() => {
            if (active) {
                setOrganizations([]);
                setOrganizationsError("Не удалось загрузить организации. Попробуйте снова.");
            }
        }).finally(() => { if (active) setOrganizationsLoading(false); });
        return () => { active = false; };
    }, [organizationAttempt]);

    const hasSelectedOrganization = !organizationsLoading && !organizationsError &&
        organizations.some(organization => organization.id === organizationId);

    const handleRegister = (e) => {
        e.preventDefault();
        setErrorMessage("");
        
        if (username.length < 6) {
            setErrorMessage("Имя пользователя должно быть не менее 6 символов");
            return;
        }
        
        if (passwordChecks()) {
            setErrorMessage("Пароль не удовлетворяет требованиям");
            return;
        }
        
        if (!hasSelectedOrganization) {
            setErrorMessage("Выберите доступную организацию для регистрации");
            return;
        }

        setShowModal(true);
    };

    const handleModalSubmit = () => {
        if (!acceptedPolicy || !acceptedPersonalData || !hasSelectedOrganization) return;

        const userData = { username, password, fullName, email, phoneNumber, role, organizationId };
        LoginAPI.register(userData)
            .then((response) => {
                if (response.status === 200) {
                    window.location.href = `${basePath}/client/registration-success`;
                } else {
                    throw new Error("Registration failed");
                }
            })
            .catch((error) => {
                console.error("Registration failed", error);
                const message = error.response?.data?.message || "Ошибка регистрации. Попробуйте снова.";
                setErrorMessage(message);
                setShowModal(false);
            });
    };

    //Берем параметры из URL 
    useEffect(() => {
        // Читаем параметры из адресной строки браузера
        const searchParams = new URLSearchParams(window.location.search);
        const emailParam = searchParams.get('email');
        const nameParam = searchParams.get('name');

        // Если параметры есть, обновляем соответствующие стейты
        if (emailParam) {
            setEmail(emailParam);
        }
        if (nameParam) {
            setFullName(nameParam);
        }
    }, []);

    return (
        <AuthLayout wide>
                <h1 className="auth-title">Регистрация</h1>
                <p className="auth-lead">Аккаунт для трекера или администратора акселерационных программ. После регистрации дождитесь подтверждения.</p>
                <a className="auth-button auth-button--secondary auth-button--yandex" href={yandexLoginUrl()}>
                    <span className="auth-yandex-mark" aria-hidden="true">Я</span>Быстрее через Яндекс
                </a>
                <div className="auth-divider">или по имени пользователя</div>
                {errorMessage && <p className="auth-message auth-message--error" role="alert">{errorMessage}</p>}
                <form className="auth-form" aria-label="Регистрация" onSubmit={handleRegister}>
                    <InputBox
                        type="text"
                        name="username"
                        placeholder="Имя пользователя в Telegram (без @)"
                        value={username}
                        onChange={(e) => setUsername(e.target.value)}
                        required
                        autoComplete="username"
                        errorText={usernameChecks()}
                    />
                    <InputBox
                        type="password"
                        name="password"
                        placeholder="Пароль"
                        value={password}
                        onChange={(e) => setPassword(e.target.value)}
                        required
                    />
                    <div className="auth-password-rules" aria-label="Требования к паролю">
                        {passwordRequirements(password, REGISTRATION_PASSWORD_SPECIAL_CHARACTERS).map(({ id, valid, hint, error }) => <span key={id} className={valid ? 'is-valid' : ''}>{password && id === 'characters' && !valid ? error : hint}</span>)}
                    </div>
                    <InputBox
                        type="text"
                        name="fullName"
                        placeholder="ФИО"
                        value={fullName}
                        onChange={(e) => setFullName(e.target.value)}
                        required
                    />
                    <InputBox
                        type="email"
                        name="email"
                        placeholder="Email"
                        value={email}
                        onChange={(e) => setEmail(e.target.value)}
                        required
                        autoComplete="off"
                    />
                    <InputBox
                        type="tel"
                        name="phoneNumber"
                        placeholder="Номер телефона"
                        value={phoneNumber}
                        onChange={(e) => setPhoneNumber(e.target.value)}
                        required
                    />
                    <div className="auth-field">
                        <label htmlFor="register-role">Роль</label>
                        <div className="auth-select">
                            <select id="register-role" className="auth-input" value={role} onChange={(e) => setRole(e.target.value)}>
                                <option value="TRACKER">Трекер</option>
                                <option value="ADMIN">Администратор</option>
                            </select>
                        </div>
                    </div>
                    <div className="auth-field">
                        <label htmlFor="register-organization">Организация</label>
                        <div className="auth-select">
                            <select id="register-organization" className="auth-input" required
                                value={organizationId} onChange={event => setOrganizationId(event.target.value)}
                                disabled={organizationsLoading || Boolean(organizationsError) || !organizations.length}
                                aria-describedby="register-organization-status">
                                <option value="">Выберите организацию</option>
                                {organizations.map(organization => <option key={organization.id} value={organization.id}>{organization.name}</option>)}
                            </select>
                        </div>
                        <div id="register-organization-status">
                            {organizationsLoading && <p role="status">Загрузка организаций…</p>}
                            {organizationsError && <p className="auth-message auth-message--error" role="alert">{organizationsError}</p>}
                            {!organizationsLoading && !organizationsError && !organizations.length && <p role="status">Нет организаций, доступных для регистрации.</p>}
                            {!organizationsLoading && (organizationsError || !organizations.length) &&
                                <button type="button" className="auth-button auth-button--secondary" onClick={() => setOrganizationAttempt(attempt => attempt + 1)}>Повторить загрузку</button>}
                        </div>
                    </div>
                    <button type="submit" className="auth-button" disabled={passwordChecks() !== "" || usernameChecks() !== "" || !hasSelectedOrganization}>
                        Зарегистрироваться
                    </button>
                </form>
                <p className="auth-bottom">Уже есть аккаунт? <a className="auth-link" href={`${basePath}/client/login`}>Войти</a></p>
            {showModal && (
                <div className="modal-overlay" onClick={() => setShowModal(false)}>
                    <div className="modal-content" onClick={(e) => e.stopPropagation()}>
                        <h2>Пользовательское соглашение</h2>
                        <div className="modal-text">
                            <div className="terms-text">
                                {termsText.split('\n').map((line, index) => (
                                    <p key={index}>{line}</p>
                                ))}
                            </div>
                        </div>

                        <div className="policy-agreements">
                            <label className="policy-agreement">
                                <input
                                    type="checkbox"
                                    checked={acceptedPolicy}
                                    onChange={(event) => setAcceptedPolicy(event.target.checked)}
                                />
                                <span>Я ознакомился с политикой в отношении обработки данных.</span>
                            </label>
                            <label className="policy-agreement">
                                <input
                                    type="checkbox"
                                    checked={acceptedPersonalData}
                                    onChange={(event) => setAcceptedPersonalData(event.target.checked)}
                                />
                                <span>Я даю согласие на обработку персональных данных.</span>
                            </label>
                        </div>

                        <div className="modal-buttons">
                            <button
                                className="register-button back-button"
                                onClick={() => setShowModal(false)}
                            >
                                Назад
                            </button>
                            <button
                                className={`register-button ${acceptedPolicy && acceptedPersonalData ? "" : "disabled"}`}
                                onClick={handleModalSubmit}
                                disabled={!acceptedPolicy || !acceptedPersonalData}
                            >
                                Принимаю
                            </button>
                        </div>
                    </div>
                </div>
            )}
        </AuthLayout>
    );
};

export default Register;
