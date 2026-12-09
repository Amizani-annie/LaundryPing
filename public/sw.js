
self.addEventListener("push", function (event) {
    let data = {
        title: "LaundryPing",
        body: "Someone has pinged you to collect your laundry!"
    };

    if (event.data) {
        try {
            data = event.data.json();
        } catch (error) {
            console.error("Invalid push notification data:", error);
        }
    }

    event.waitUntil(
        self.registration.showNotification(data.title, {
            body: data.body,
            icon: "/icon.png",
            badge: "/icon.png",
            tag: "laundry-ping",
            data: {
                url: "/"
            }
        })
    );
});

self.addEventListener("notificationclick", function (event) {
    event.notification.close();

    event.waitUntil(
        clients.matchAll({
            type: "window",
            includeUncontrolled: true
        }).then(function (clientList) {
            for (const client of clientList) {
                if ("focus" in client) {
                    return client.focus();
                }
            }

            return clients.openWindow("/");
        })
    );
});
