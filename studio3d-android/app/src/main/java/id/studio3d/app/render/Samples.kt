package id.studio3d.app.render

import id.studio3d.app.core.CameraMove
import id.studio3d.app.core.Mood
import id.studio3d.app.core.Move
import id.studio3d.app.core.MusicMood
import id.studio3d.app.core.Prop
import id.studio3d.app.core.Setting3D
import id.studio3d.app.core.Shot
import id.studio3d.app.core.Storyboard

object Samples {
    val demo = Storyboard(
        MusicMood.CERIA,
        listOf(
            Shot("Satu hari di planet Venus lebih lama dari satu tahunnya!", "SERIUS?", Setting3D.LUAR_ANGKASA, Move.MELAMBAI, Mood.KAGET, CameraMove.MENDEKAT, listOf(Prop.PLANET, Prop.TANDA_TANYA)),
            Shot("Venus berputar sangat lambat, sekali putaran butuh dua ratus empat puluh tiga hari bumi.", "243 HARI", Setting3D.LUAR_ANGKASA, Move.JALAN, Mood.NETRAL, CameraMove.ORBIT, listOf(Prop.PLANET, Prop.ROKET)),
            Shot("Padahal mengelilingi matahari cuma dua ratus dua puluh lima hari.", "225 HARI", Setting3D.PASIR, Move.MENGANGGUK, Mood.NETRAL, CameraMove.RENDAH, listOf(Prop.GRAFIK_NAIK, Prop.LAMPU_IDE)),
            Shot("Jadi di sana kamu ulang tahun sebelum harimu selesai!", "ULANG TAHUN", Setting3D.PANGGUNG, Move.JOGET, Mood.KAGET, CameraMove.MENJAUH, listOf(Prop.KADO, Prop.BINTANG, Prop.HATI)),
        ),
    )
}
