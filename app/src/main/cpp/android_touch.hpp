// Comandi touch e sterzo col giroscopio: la TouchOverlay (Java) manda lo stato con nativeSetPad,
// window.cpp (poll_port) lo legge per il primo controller insieme a tastiera e gamepad.
#pragma once
#include <cstdint>

namespace ps2::android {

// Aggiunge i tasti premuti sullo schermo; lo sterzo va sulla levetta sinistra quando nessun altro la muove.
void read_touch(std::uint16_t &pressed, std::uint8_t &lx, std::uint8_t &ly, std::uint8_t &rx, std::uint8_t &ry, std::uint8_t &l2,
                std::uint8_t &r2);

}  // namespace ps2::android
