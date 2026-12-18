package com.mukuyujuniorschool.portal.learners;

/**
 * Form input for one guardian contact, matching the web
 * saveGuardianContact fields. {@code id} is the existing contact id
 * when editing, or null for a new contact (a provisional client id is
 * minted locally). Preferred channel is phone, email or in_person.
 */
public final class GuardianInput {
    public String id;
    public String name;
    public String relationship;
    public String phone;
    public String email;
    public String preferredChannel;
    public String notes;

    public GuardianInput() { }

    public GuardianInput(String name, String relationship, String phone,
                         String email, String preferredChannel, String notes) {
        this.name = name;
        this.relationship = relationship;
        this.phone = phone;
        this.email = email;
        this.preferredChannel = preferredChannel;
        this.notes = notes;
    }
}
