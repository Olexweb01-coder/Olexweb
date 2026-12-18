package com.olexweb.meet;

/** A part of Olexweb Meet that stays on the website (Earn, payments, certificates, community, mentors, help,
 *  policies), shown inside the app with a title bar and signed in with the app's own sign-in. */
public class WebPage extends CallScreen {
    @Override protected boolean isPage() { return true; }
}
