import React from "react";
import mark from "./trackme-mark.svg";
import "./AuthLayout.css";

const AuthLayout = ({children, wide = false}) => (
    <main className="auth-page">
        <div className="auth-brand" aria-label="TrackMe">
            <img src={mark} width="28" height="32" alt="" />
            <span>TrackMe</span>
        </div>
        <section className={`auth-card${wide ? " auth-card--wide" : ""}`}>
            {children}
        </section>
    </main>
);

export default AuthLayout;
