import React from "react";
import AuthLayout from "../AuthLayout";

const RegistrationSuccess = () => {
    return (
        <AuthLayout>
            <h1 className="auth-title">Проверьте почту</h1>
            <p className="auth-lead">Мы отправили письмо со ссылкой для подтверждения регистрации.</p>
            <p className="auth-hint">Письма нет? Проверьте папку «Спам». Если ссылка устарела — пройдите регистрацию ещё раз.</p>
        </AuthLayout>
    );
};

export default RegistrationSuccess;
