import { useState } from "react";
import LoginAPI from "../../services/login-service";
import AuthLayout from "../AuthLayout";


const errorMessages = {
    "$account.does.not.exist": "Пользователь с таким email не найден.",
};


const PasswordRecovery = () => {
    const basePath = process.env.REACT_APP_BASE_PATH || "";
    const [email, setEmail] = useState("");
    const [status, setStatus] = useState(null);
    const [loading, setLoading] = useState(false);

    const handleSubmit = async (e) => {
        e.preventDefault();
        setLoading(true);
        setStatus(null);

        try {
            await LoginAPI.recoveryPassword(email);
            setStatus({ type: "success" });
        } catch (error) {
            const message = errorMessages[error.response?.data?.message]
                || error.response?.data?.message
                || "Что-то пошло не так.";

            setStatus({ type: "error", message });
        } finally {
            setLoading(false);
        }
    };

    return (
        <AuthLayout>
                <h1 className="auth-title">Восстановление пароля</h1>
                <p className="auth-lead">Укажите почту, с которой регистрировались. Пришлём ссылку, чтобы задать новый пароль.</p>

                {status?.type === "success" ? (
                    <p className="auth-message auth-message--success" role="status">
                        Письмо с инструкциями отправлено на {email}
                    </p>
                )  : (
                    <form className="auth-form" onSubmit={handleSubmit}>
                        <div className="auth-field">
                        <label htmlFor="recovery-email">Почта</label>
                        <input id="recovery-email"
                            type="email"
                            className="auth-input"
                            placeholder="name@example.com"
                            required
                            value={email}
                            onChange={(e) => setEmail(e.target.value)}
                            disabled={loading}
                        />
                        </div>

                {status?.type === "error" && (
                    <p className="auth-message auth-message--error" role="alert">
                        {status.message}
                    </p>
                )}
                        <button
                            type="submit"
                            className="auth-button"
                            disabled={loading}
                        >
                            {loading ? "Отправка..." : "Отправить ссылку"}
                        </button>
                    </form>
                )}

                <p className="auth-hint auth-back">Регистрировались через Яндекс? Пароль не нужен — войдите через Яндекс на странице входа.</p>
                <p className="auth-bottom"><a className="auth-link" href={`${basePath}/client/login`}>Вернуться ко входу</a></p>
        </AuthLayout>
    );
};

export default PasswordRecovery;
