
import { auth } from "./firebase-config.js";

import {
    createUserWithEmailAndPassword,
    signInWithEmailAndPassword,
    signOut,
    onAuthStateChanged
} from "https://www.gstatic.com/firebasejs/13.4.0/firebase-auth.js";

export function registerAccount(email, password) {
    return createUserWithEmailAndPassword(auth, email, password);
}

export function loginAccount(email, password) {
    return signInWithEmailAndPassword(auth, email, password);
}

export function logoutAccount() {
    return signOut(auth);
}

export function checkLogin(callback) {
    return onAuthStateChanged(auth, callback);
}

export async function getLoginToken() {
    const user = auth.currentUser;

    if (!user) {
        throw new Error("Please log in first.");
    }

    return await user.getIdToken();
}
