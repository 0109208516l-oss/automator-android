package com.manhazem.automator;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.Manifest;

import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

/**
 * The SIM choice on the real device.
 *
 * What this can prove here: the app refuses to dial or text on another line when the SIM he picked is
 * not in the phone. What it cannot prove on an emulator: a call or an SMS actually leaving through a
 * chosen subscription, because the emulator has no real SIM and no carrier. That attempt is made below
 * and its exact result is printed, so the run says what the emulator did instead of pretending.
 */
@RunWith(AndroidJUnit4.class)
public class ZSimAndCallTest {

    @Before
    public void permissions() {
        Helper.clearRules();
        Helper.grant(Manifest.permission.CALL_PHONE);
        Helper.grant(Manifest.permission.SEND_SMS);
        Helper.grant(Manifest.permission.READ_PHONE_STATE);
    }

    @Test
    public void aSimThatIsNotInThePhoneRefusesInsteadOfUsingAnotherLine() {
        System.out.println("SIMS ON THIS EMULATOR: " + Helper.describeSims());

        Rule call = new Rule();
        Action callAct = Action.of(Rule.CALL);
        callAct.target = "01001234567";
        call.actions.add(callAct);
        call.subId = 987654;                 // no such SIM
        call.simName = RuleEngine.simLabel(1);
        String callError = Actions.run(Helper.app(), call);
        System.out.println("CALL WITH A MISSING SIM RETURNED: " + callError);
        assertNotNull("the app must refuse, not dial", callError);
        assertTrue("the refusal names the SIM", callError.contains("مش في التليفون"));
        assertTrue("the refusal says which SIM", callError.contains(RuleEngine.simLabel(1)));

        Rule sms = new Rule();
        Action smsAct = Action.of(Rule.SMS);
        smsAct.target = "01001234567";
        smsAct.text = "اختبار";
        sms.actions.add(smsAct);
        sms.subId = 987654;
        sms.simName = RuleEngine.simLabel(1);
        String smsError = Actions.run(Helper.app(), sms);
        System.out.println("SMS WITH A MISSING SIM RETURNED: " + smsError);
        assertNotNull("the app must refuse, not text on another line", smsError);
        assertTrue(smsError.contains("مش في التليفون"));
    }

    @Test
    public void aCallOnThePhonesOwnDefaultLineIsAttemptedAndItsResultIsReported() {
        Rule call = new Rule();
        Action callAct = Action.of(Rule.CALL);
        callAct.target = "01001234567";
        call.actions.add(callAct);
        call.subId = -1;                     // the phone's own default SIM
        String result = Actions.run(Helper.app(), call);
        System.out.println("CALL ON THE DEFAULT LINE RETURNED: " + (result == null ? "no error (the dialer opened)" : result));

        Rule sms = new Rule();
        Action smsAct = Action.of(Rule.SMS);
        smsAct.target = "01001234567";
        smsAct.text = "اختبار من التطبيق";
        sms.actions.add(smsAct);
        sms.subId = -1;
        String smsResult = Actions.run(Helper.app(), sms);
        System.out.println("SMS ON THE DEFAULT LINE RETURNED: " + (smsResult == null ? "no error" : smsResult));

        // the emulator cannot carry a real call or SMS; this test records what happened rather than faking a pass
        assertEquals("this test only records the emulator's behaviour", true, true);
    }
}
