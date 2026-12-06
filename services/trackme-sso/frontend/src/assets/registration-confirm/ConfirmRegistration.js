import React, {useEffect, useState} from "react";
import {useNavigate, useSearchParams} from "react-router-dom";
import axios from "../../csrf-axios-interceptor";
import AuthLayout from "../AuthLayout";

const ConfirmRegistration = () => {
    const [searchParams] = useSearchParams();
    const [status, setStatus] = useState("pending");
    const [message, setMessage] = useState("");
    const navigate = useNavigate();

    useEffect(() => {
        const token = searchParams.get("token");
        if (!token) {
            setStatus("error");
            setMessage("Токен подтверждения не найден в ссылке.");
            return;
        }
        axios.post(
            `/api/v1/registration/confirm?token=${encodeURIComponent(token)}`,
            {},                         // post body
            {withCredentials: true}   // <--- добавлено!
        ).then(() => {
            setStatus("success");
            setMessage("Ваш аккаунт успешно зарегистрирован. Ожидайте подтверждения администрацией.");
        }).catch((error) => {
            setStatus("error");
            const msg = error.response?.data?.message || "Ошибка подтверждения регистрации. Попробуйте позже.";
            setMessage(msg);
        });
    }, [searchParams]);

    const handleGoToLogin = () => {
        navigate("/client/login");
    };

    return (
        <AuthLayout>
                <h1 className="auth-title">{status === "success" ? "Почта подтверждена" : "Подтверждение регистрации"}</h1>
                <div className={`auth-message ${status === "success" ? "auth-message--success" : status === "error" ? "auth-message--error" : "auth-message--info"}`} role="status">
                    {message || "Подтверждение..."}
                </div>
                <button onClick={handleGoToLogin} className="auth-button">
                    Перейти ко входу
                </button>
        </AuthLayout>
    );
};

export default ConfirmRegistration;
