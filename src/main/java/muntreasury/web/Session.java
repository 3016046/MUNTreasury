package muntreasury.web;

/** Who is logged in: their role and the name they gave. */
public record Session(Role role, String name) {
    public boolean canEdit() {
        return role == Role.EDITOR;
    }
}
