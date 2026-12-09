package muntreasury.model;

/**
 * A club member who holds some of the club's money.
 * Members are never deleted, only marked inactive, so old transactions keep their names.
 */
public class Member {
    private final int id;
    private final String name;
    private boolean active;

    public Member(int id, String name, boolean active) {
        this.id = id;
        this.name = name;
        this.active = active;
    }

    public int getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public boolean isActive() {
        return active;
    }

    public void setActive(boolean active) {
        this.active = active;
    }

    @Override
    public String toString() {
        return name;
    }
}
