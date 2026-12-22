//! Wake-on-LAN Magic Packet builder (6x 0xFF + 16x 6-byte MAC = 102 bytes).

pub fn parse_mac(mac: &str) -> Result<[u8; 6], String> {
    let cleaned: String = mac
        .chars()
        .filter(|c| c.is_ascii_hexdigit())
        .collect();
    if cleaned.len() != 12 {
        return Err("Неверный MAC-адрес (ожидается формат AA:BB:CC:DD:EE:FF)".to_string());
    }
    let mut bytes = [0u8; 6];
    for i in 0..6 {
        let slice = &cleaned[i * 2..i * 2 + 2];
        bytes[i] = u8::from_str_radix(slice, 16)
            .map_err(|_| "Ошибка разбора hex в MAC-адресе".to_string())?;
    }
    Ok(bytes)
}

pub fn build_magic_packet(mac: &str) -> Result<[u8; 102], String> {
    let mac_bytes = parse_mac(mac)?;
    let mut packet = [0u8; 102];
    for b in packet.iter_mut().take(6) {
        *b = 0xFF;
    }
    for i in 0..16 {
        let start = 6 + i * 6;
        packet[start..start + 6].copy_from_slice(&mac_bytes);
    }
    Ok(packet)
}
