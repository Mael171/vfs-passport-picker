package com.vfs.passport;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.GridLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

public class GalleryActivity extends AppCompatActivity {

    private RecyclerView recyclerView;
    private List<Uri> imageUris = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_gallery);

        recyclerView = findViewById(R.id.recycler_gallery);
        recyclerView.setLayoutManager(new GridLayoutManager(this, 3));

        loadImages();

        if (imageUris.isEmpty()) {
            Toast.makeText(this, "Nenhuma imagem encontrada", Toast.LENGTH_SHORT).show();
            finish();
            return;
        }

        recyclerView.setAdapter(new GalleryAdapter());
    }

    private void loadImages() {
        String[] projection = {
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.DISPLAY_NAME,
            MediaStore.Images.Media.DATA
        };
        String sortOrder = MediaStore.Images.Media.DATE_ADDED + " DESC";

        try (Cursor cursor = getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection, null, null, sortOrder)) {
            if (cursor != null) {
                int idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID);
                while (cursor.moveToNext()) {
                    long id = cursor.getLong(idCol);
                    Uri uri = ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id);
                    imageUris.add(uri);
                    if (imageUris.size() >= 200) break; // limitar a 200 imagens
                }
            }
        } catch (Exception e) {
            Toast.makeText(this, "Erro ao carregar imagens: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private class GalleryAdapter extends RecyclerView.Adapter<GalleryAdapter.VH> {

        @NonNull
        @Override
        public VH onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            ImageView iv = new ImageView(GalleryActivity.this);
            int size = parent.getWidth() / 3;
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(size, size);
            lp.setMargins(2, 2, 2, 2);
            iv.setLayoutParams(lp);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            return new VH(iv);
        }

        @Override
        public void onBindViewHolder(@NonNull VH holder, int position) {
            Uri uri = imageUris.get(position);
            holder.imageView.setImageURI(uri);
            holder.imageView.setOnClickListener(v -> {
                // Obter o caminho real do ficheiro
                String path = getPathFromUri(uri);
                if (path != null) {
                    Intent result = new Intent();
                    result.putExtra("image_path", path);
                    setResult(RESULT_OK, result);
                    finish();
                } else {
                    // Fallback: usar URI directamente via content
                    Intent result = new Intent();
                    result.putExtra("image_uri", uri.toString());
                    setResult(RESULT_OK, result);
                    finish();
                }
            });
        }

        @Override
        public int getItemCount() {
            return imageUris.size();
        }

        class VH extends RecyclerView.ViewHolder {
            ImageView imageView;
            VH(ImageView v) {
                super(v);
                imageView = v;
            }
        }
    }

    private String getPathFromUri(Uri uri) {
        String[] projection = {MediaStore.Images.Media.DATA};
        try (Cursor cursor = getContentResolver().query(uri, projection, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                int col = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.DATA);
                return cursor.getString(col);
            }
        } catch (Exception e) {
            // ignore
        }
        return null;
    }
}
