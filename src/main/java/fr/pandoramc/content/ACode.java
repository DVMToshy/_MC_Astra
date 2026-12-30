package fr.pandoramc.content;

import java.util.UUID;

/** Bloc-entité gardé par un code (coffre-fort, digicode) : ce que le menu staff F6 peut y changer. */
interface ACode {
    UUID owner();

    void setCodeByStaff(String code);

    void clearCode();
}
