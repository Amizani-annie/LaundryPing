
import { auth } from "./firebase-config.js";

export async function apiRequest(path, options = {}) {
    const user = auth.currentUser;

    if (!user) {
        throw new Error("Please log in first.");
    }

    const token = await user.getIdToken();

    const headers = {
        ...options.headers,
        "Authorization": "Bearer " + token
    };

    const response = await fetch(path, {
        ...options,
        headers
    });

    const result = await response.json();

    if (!response.ok) {
        throw new Error(result.message || "Request failed.");
    }

    return result;
}
