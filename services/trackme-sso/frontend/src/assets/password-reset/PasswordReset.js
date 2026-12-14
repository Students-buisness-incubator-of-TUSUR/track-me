import { useState } from "react";
import { useLocation } from "react-router-dom";

import LoginAPI from "../../services/login-service";
import InputBox from "../input-box/InputBox";
import AuthLayout from "../AuthLayout";

import { passwordChecks } from "../../utils/password-validation";

const PasswordReset = () => {
    const basePath = process.env.REACT_APP_BASE_PATH || "";
    const [password, setPassword] = useState("");
    const [confirmPassword, setConfirmPassword] = useState("");
    const [status, setStatus] = useState(null);
    const [loading, setLoading] = useState(false);

    const token = new URLSearchParams(useLocation().search).get("token");

    const handleSubmit = async (e) => {
        e.preventDefault();
        setLoading(true);
        setStatus(null);
        try {
            await LoginAPI.resetPassword(token, password);
            setStatus("success");
        } catch {
            setStatus("error");
        } finally {
            setLoading(false);
        }
    };

    return (
        <AuthLayout>
                <h1 className="auth-title">Придумайте новый пароль</h1>

                {status === "success" ? (
                    <p className="auth-message auth-message--success" role="status">
                        Пароль успешно изменён.{" "}
                        <a href={`${basePath}/client/login`} className="auth-link">Войти</a>
                    </p>
                ) : (
                    <form className="auth-form" onSubmit={handleSubmit}>
                        <InputBox
                            type="password"
                            placeholder="Новый пароль"
                            value={password}
                            onChange={(e) => setPassword(e.target.value)}
                            errorText={passwordChecks(password)}
                            required
                        />
                        <InputBox
                            type="password"
                            placeholder="Повторите пароль"
                            value={confirmPassword}
                            onChange={(e) => setConfirmPassword(e.target.value)}
                            errorText={
                                confirmPassword && password !== confirmPassword
                                    ? "\u{2022} пароли не совпадают"
                                    : ""
                            }
                            required
                        />
                        {status === "error" && (
                            <p className="auth-message auth-message--error" role="alert">
                                Что-то пошло не так. Ссылка могла устареть.
                            </p>
                        )}
                        <button
                            type="submit"
                            className="auth-button"
                            disabled={
                                loading ||
                                passwordChecks(password) !== ""||
                                password !== confirmPassword
                            }
                        >
                            {loading ? "Сохранение..." : "Сохранить пароль"}
                        </button>
                    </form>
                )}
                {status !== "success" && <p className="auth-bottom"><a className="auth-link" href={`${basePath}/client/recovery`}>Запросить новую ссылку</a></p>}
        </AuthLayout>
    );
};

export default PasswordReset;
