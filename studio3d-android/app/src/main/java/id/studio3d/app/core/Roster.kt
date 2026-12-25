package id.studio3d.app.core

object Roster {
    /** Menambah karyawan inti yang belum ada pada data versi lama tanpa mengubah yang sudah disunting pemilik. */
    fun complete(staff: List<Employee>, now: Long) = staff + initial(now).filter { new -> staff.none { it.id == new.id } }

    private val names = mapOf(
        Platform.YOUTUBE to listOf("Raka", "Sinta", "Bimo", "Laras", "Damar", "Wulan", "Jaya", "Putri", "Galih", "Seno"),
        Platform.TIKTOK to listOf("Nadia", "Fajar", "Kirana", "Reza", "Ayu", "Tegar", "Mira", "Bagas", "Citra", "Aldo"),
        Platform.INSTAGRAM to listOf("Amara", "Dimas", "Lintang", "Yoga", "Sekar", "Ilham", "Tiara", "Arga", "Melati", "Nares"),
        Platform.FACEBOOK to listOf("Bayu", "Ratna", "Surya", "Indah", "Krisna", "Dewi", "Panji", "Kartika", "Hendra", "Joko"),
    )

    private val teamRoles = listOf(
        Role.CHANNEL_HEAD to "Memilih ide terbaik dari meja riset, menulis brief produksi, dan menjaga arah channel sesuai niche dan playbook.",
        Role.TREND to "Memantau tren, topik panas, dan format yang sedang naik, lalu mengubahnya jadi ide video 3D pendek yang orisinal.",
        Role.TIMING to "Meriset jam ramai penonton per hari dan menggabungkannya dengan performa nyata channel untuk menentukan jadwal tayang.",
        Role.WRITER to "Menulis hook 2 detik pertama, naskah narasi, judul, caption, dan hashtag.",
        Role.DIRECTOR to "Menerjemahkan naskah jadi adegan 3D: latar, gerak maskot, ekspresi, kamera, dan properti.",
        Role.QC to "Memeriksa fakta, hak cipta, aturan platform, dan daya tarik hook sebelum video dirender. Berhak menolak.",
        Role.RENDER to "Merender adegan 3D, suara, musik, dan teks menjadi video vertikal 9:16 di ponsel ini.",
        Role.PUBLISHER to "Mengunggah video tepat pada slotnya dan memastikan statusnya tayang.",
        Role.ANALYST to "Membaca angka performa, memperbarui playbook, dan mengusulkan perekrutan spesialis saat tren berubah.",
        Role.MODELER to "Membangun benda 3D khusus tiap video di SolidCraft lewat Claude Code, lalu menyerahkannya ke Teknisi Render.",
    )

    fun initial(now: Long): List<Employee> = listOf(
        Employee(
            "ceo", null, Role.DIRECTOR_GENERAL, "Ibu Maharani", Role.DIRECTOR_GENERAL.title,
            "Mengawasi keempat tim, membandingkan hasil antar channel, dan menulis resume harian untuk pemilik.", now,
        ),
        Employee("clipper", null, Role.CLIPPER, "Rangga", Role.CLIPPER.title, "Mendengarkan video panjang, memilih momen paling kuat, lalu memotongnya jadi klip vertikal berteks.", now),
        Employee("affiliate", null, Role.AFFILIATE, "Vina", Role.AFFILIATE.title, "Menyusun sudut jual yang jujur untuk produk afiliasi dan membagi videonya ke tiap platform.", now),
    ) + Platform.entries.flatMap { p ->
        teamRoles.mapIndexed { i, (role, desk) ->
            Employee("${p.name}-${role.name}", p, role, names.getValue(p)[i], role.title, desk, now)
        }
    }
}
