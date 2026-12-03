package com.herbarium.home;

import android.content.ContentProviderOperation;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.provider.ContactsContract;
import android.provider.ContactsContract.CommonDataKinds.Phone;
import android.provider.ContactsContract.CommonDataKinds.StructuredName;
import android.provider.ContactsContract.Data;
import android.provider.ContactsContract.RawContacts;

import java.util.ArrayList;
import java.util.List;

/**
 * The phone's address book, kept by Herbarium itself: add a person, change a name or number, mark a favourite.
 * Saves into Android's own contacts (so calls, texts and every other app see the same people), on the phone
 * itself rather than in an online account. Nothing here deletes anyone.
 */
final class People {
    private People() {}

    static final class Person {
        long contact, nameRow, phoneRow; String name = "", number = ""; boolean favourite;
    }

    /** Everyone with a phone number, by name. */
    static List<Person> all(Context c) {
        List<Person> out = new ArrayList<>();
        java.util.Map<Long, Person> byContact = new java.util.LinkedHashMap<>();
        try (Cursor cur = c.getContentResolver().query(Phone.CONTENT_URI,
                new String[]{Phone.CONTACT_ID, Phone.DISPLAY_NAME, Phone.NUMBER, Phone._ID, Phone.STARRED},
                null, null, Phone.DISPLAY_NAME + " COLLATE NOCASE")) {
            while (cur != null && cur.moveToNext()) {
                long id = cur.getLong(0);
                if (byContact.containsKey(id)) continue;          // the first number is the one shown
                Person p = new Person(); p.contact = id; p.name = cur.getString(1) == null ? "" : cur.getString(1);
                p.number = cur.getString(2) == null ? "" : cur.getString(2); p.phoneRow = cur.getLong(3); p.favourite = cur.getInt(4) == 1;
                byContact.put(id, p);
            }
        } catch (Exception x) { Problems.note("People.all", x); }
        out.addAll(byContact.values());
        return out;
    }

    /** The row holding a person's name (looked up only when it's about to change). */
    private static long nameRow(Context c, long contact) {
        try (Cursor cur = c.getContentResolver().query(Data.CONTENT_URI, new String[]{Data._ID},
                Data.CONTACT_ID + "=? AND " + Data.MIMETYPE + "=?", new String[]{String.valueOf(contact), StructuredName.CONTENT_ITEM_TYPE}, null)) {
            if (cur != null && cur.moveToFirst()) return cur.getLong(0);
        } catch (Exception x) { Problems.note("People.nameRow", x); }
        return 0;
    }

    /** A new person on the phone. Returns "" when saved, else what went wrong in plain words. */
    static String add(Context c, String name, String number, boolean favourite) {
        String err = check(name, number);
        if (!err.isEmpty()) return err;
        ArrayList<ContentProviderOperation> ops = new ArrayList<>();
        ops.add(ContentProviderOperation.newInsert(RawContacts.CONTENT_URI)
                .withValue(RawContacts.ACCOUNT_TYPE, null).withValue(RawContacts.ACCOUNT_NAME, null)
                .withValue(RawContacts.STARRED, favourite ? 1 : 0).build());
        ops.add(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0)
                .withValue(Data.MIMETYPE, StructuredName.CONTENT_ITEM_TYPE).withValue(StructuredName.DISPLAY_NAME, name.trim()).build());
        ops.add(ContentProviderOperation.newInsert(Data.CONTENT_URI).withValueBackReference(Data.RAW_CONTACT_ID, 0)
                .withValue(Data.MIMETYPE, Phone.CONTENT_ITEM_TYPE).withValue(Phone.NUMBER, number.trim())
                .withValue(Phone.TYPE, Phone.TYPE_MOBILE).build());
        try { c.getContentResolver().applyBatch(ContactsContract.AUTHORITY, ops); return ""; }
        catch (Exception x) { Problems.note("People.add", x); return "The phone wouldn't save it. Check Herbarium may change the contacts."; }
    }

    /** A new name or number for someone already saved. */
    static String change(Context c, Person p, String name, String number, boolean favourite) {
        String err = check(name, number);
        if (!err.isEmpty()) return err;
        try {
            if (p.nameRow == 0) p.nameRow = nameRow(c, p.contact);
            if (p.nameRow > 0 && !name.trim().equals(p.name)) {
                ContentValues v = new ContentValues(); v.put(StructuredName.DISPLAY_NAME, name.trim());
                v.putNull(StructuredName.GIVEN_NAME); v.putNull(StructuredName.FAMILY_NAME); v.putNull(StructuredName.MIDDLE_NAME);
                c.getContentResolver().update(Data.CONTENT_URI, v, Data._ID + "=?", new String[]{String.valueOf(p.nameRow)});
            }
            if (p.phoneRow > 0 && !number.trim().equals(p.number)) {
                ContentValues v = new ContentValues(); v.put(Phone.NUMBER, number.trim()); v.putNull(Phone.NORMALIZED_NUMBER);
                c.getContentResolver().update(Data.CONTENT_URI, v, Data._ID + "=?", new String[]{String.valueOf(p.phoneRow)});
            }
            if (favourite != p.favourite) {
                ContentValues v = new ContentValues(); v.put(ContactsContract.Contacts.STARRED, favourite ? 1 : 0);
                c.getContentResolver().update(ContactsContract.Contacts.CONTENT_URI, v, ContactsContract.Contacts._ID + "=?", new String[]{String.valueOf(p.contact)});
            }
            return "";
        } catch (Exception x) { Problems.note("People.change", x); return "The phone wouldn't save it. Check Herbarium may change the contacts."; }
    }

    /** What's wrong with a name and number, in plain words ("" when they're fine). Checked in tests/Checks.java. */
    static String check(String name, String number) {
        if (name == null || name.trim().isEmpty()) return "Type a name.";
        String digits = number == null ? "" : number.replaceAll("[^0-9]", "");
        if (digits.length() < 3) return "Type the phone number.";
        if (digits.length() > 15) return "That number is too long.";
        return "";
    }
}
