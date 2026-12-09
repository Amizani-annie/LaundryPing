
import { auth, messaging } from "./firebase-config.js";
import { getToken, onMessage } from "https://www.gstatic.com/firebasejs/13.4.0/firebase-messaging.js";

const vapidKey = "BPUX_A4wMML3exDMGl7mLD2qPT697-ntJcw1Fl70GL47swyLGCPo2NPpK2yROb5SA0ewd1LOkVXTM4pHzmr0rbM";

export async function enableNotifications() {
    try {
        const permission = await Notification.requestPermission();

        if (permission !== "granted") {
            throw new Error("Notification permission was not granted.");
        }

        const registration = await navigator.serviceWorker.register(
            "/firebase-messaging-sw.js"
        );

        const token = await getToken(messaging, {
            vapidKey: vapidKey,
            serviceWorkerRegistration: registration
        });

        if (!token) {
            throw new Error("Could not obtain notification token.");
        }

        const user = auth.currentUser;

        if (!user) {
            throw new Error("Please log in first.");
        }

        const idToken = await user.getIdToken();

        const response = await fetch("/api/register-token", {
            method: "POST",
            headers: {
                "Content-Type": "application/x-www-form-urlencoded",
                "Authorization": "Bearer " + idToken
            },
            body: new URLSearchParams({ token: token })
        });

        const result = await response.json();

        if (!response.ok) {
            throw new Error(result.message);
        }

        return result.message;

    } catch (error) {
        console.error("Notification setup failed:", error);
        throw error;
    }
}

export function listenForNotifications(callback) {
    return onMessage(messaging, callback);
}
