importScripts('https://www.gstatic.com/firebasejs/13.4.0/firebase-app-compat.js');
importScripts('https://www.gstatic.com/firebasejs/13.4.0/firebase-messaging-compat.js');

firebase.initializeApp({
    apiKey: "AIzaSyAe6rWi4l4s5coqGaC1izj6QCju8EM8y4Q",
    authDomain: "laundryping.firebaseapp.com",
    projectId: "laundryping",
    storageBucket: "laundryping.firebasestorage.app",
    messagingSenderId: "611201735984",
    appId: "1:611201735984:web:3057a3d8d2191184297cf5"
});

const messaging = firebase.messaging();
