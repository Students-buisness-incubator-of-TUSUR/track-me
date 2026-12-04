import React, {useEffect, useState} from "react";
import {useLocation} from "react-router-dom";
import AuthLayout from "../AuthLayout";
import {yandexLoginUrl} from "../yandex-login-url";

const Login = () => {
    const basePath = process.env.REACT_APP_BASE_PATH || "";
    const [username, setUsername] = useState("");
    const [password, setPassword] = useState("");
    const [showPassword, setShowPassword] = useState(false);
    const [errorMessage, setErrorMessage] = useState("");
    const location = useLocation();

    const [csrfToken, setCsrfToken] = useState("");
    const [csrfParameterName, setCsrfParameterName] = useState("_csrf");

    useEffect(() => {
        fetch(`${basePath}/api/csrf`, {credentials: 'same-origin'})
            .then(r => r.json())
            .then(data => {
                setCsrfToken(data.token);
                setCsrfParameterName(data.parameterName);
            });
    }, [basePath]);


    useEffect(() => {
        // Проверка: если пришли на страницу с query ?error или error в state - выводим ошибку
        const params = new URLSearchParams(location.search);
        if (params.has("error")) {
            setErrorMessage("Неверный логин или пароль.");
        }
    }, [location]);

    const params = new URLSearchParams(location.search);

    return (
        <AuthLayout>
            <h1 className="auth-title">Вход в TrackMe</h1>
            {params.has("sessionExpired") && <p className="auth-message auth-message--info" role="status">Сессия истекла. Войдите снова.</p>}
            {params.has("logout") && <p className="auth-message auth-message--success" role="status">Вы вышли из аккаунта.</p>}
            <a className="auth-button auth-button--secondary auth-button--yandex" href={yandexLoginUrl()}>
                <span className="auth-yandex-mark" aria-hidden="true">Я</span>Войти через Яндекс
            </a>
            <div className="auth-divider">или по имени пользователя</div>
            {errorMessage && <p className="auth-message auth-message--error" role="alert">{errorMessage}</p>}
            <form className="auth-form" method="POST" action={`${basePath}/client/login`} autoComplete="username">
                <div className="auth-field">
                    <label htmlFor="login-username">Имя пользователя в Telegram</label>
                    <input id="login-username" className="auth-input" type="text" name="username"
                           placeholder="Без @" value={username} onChange={event => setUsername(event.target.value)}
                           required autoComplete="username" />
                </div>
                <div className="auth-field">
                    <div className="auth-field__heading">
                        <label htmlFor="login-password">Пароль</label>
                        <a className="auth-link" href={`${basePath}/client/recovery`}>Забыли пароль?</a>
                    </div>
                    <div className="auth-password">
                        <input id="login-password" className="auth-input" type={showPassword ? "text" : "password"}
                               name="password" placeholder="Пароль" value={password}
                               onChange={event => setPassword(event.target.value)} required autoComplete="current-password" />
                        <button type="button" className="auth-show" onClick={() => setShowPassword(value => !value)}
                                aria-label={showPassword ? "Скрыть пароль" : "Показать пароль"}>
                            {showPassword ? "Скрыть" : "Показать"}
                        </button>
                    </div>
                </div>
                <input type="hidden" name={csrfParameterName} value={csrfToken} />
                <button type="submit" className="auth-button">Войти</button>
            </form>
            <p className="auth-bottom">Нет аккаунта? <a className="auth-link" href={`${basePath}/client/registration`}>Зарегистрироваться</a></p>
        </AuthLayout>
    );
};

export default Login;
